package com.atlantic.crm.security;

import com.atlantic.crm.auth.*;
import com.atlantic.crm.identity.*;
import com.atlantic.crm.security.filter.*;
import com.atlantic.crm.shared.*;
import java.net.URI;
import java.time.Clock;
import java.util.*;
import javax.sql.DataSource;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.web.cors.*;
import org.springframework.web.filter.CorsFilter;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Explicit opt-in only. DataSource is supplied by the authorized environment; never creates a schema.
 * BootstrapSecurityConfig stays unchanged as the final catch-all. */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="crm.api.enabled",havingValue="true")
public class ResourceSecurityConfig {
    private final URI origin;
    private final boolean dev,commercial,customers,opportunities,tasks,imports,visits,aftersales,campaigns,routingAdmin,readWorkspaces,proposalLab;
    private final byte[] csrfKey, rateKey, cursorKey;
    public ResourceSecurityConfig(Environment env) {
        if(!env.getProperty("crm.auth.enabled",Boolean.class,false)||!env.getProperty("crm.identity.enabled",Boolean.class,false))
            throw new IllegalStateException("Both approved modules must be explicitly enabled");
        if(env.getProperty("spring.flyway.enabled",Boolean.class,false) ||
            !"never".equals(env.getProperty("spring.sql.init.mode","never")))
            throw new IllegalStateException("Automatic database initialization forbidden");
        try { origin=URI.create(env.getRequiredProperty("crm.api.browser-origin")); }
        catch(RuntimeException ex) { throw new IllegalStateException("Explicit browser origin required"); }
        dev=env.getProperty("crm.api.dev-loopback",Boolean.class,false);
        commercial=env.getProperty("crm.commercial.enabled",Boolean.class,false);
        customers=commercial&&env.getProperty("crm.customer.enabled",Boolean.class,false);
        opportunities=commercial&&env.getProperty("crm.opportunity.enabled",Boolean.class,false);
        tasks=commercial&&env.getProperty("crm.task.enabled",Boolean.class,false);
        imports=commercial&&env.getProperty("crm.importcsv.enabled",Boolean.class,false);
        visits=commercial&&env.getProperty("crm.visit.enabled",Boolean.class,false);
        aftersales=commercial&&env.getProperty("crm.aftersales.enabled",Boolean.class,false);
        campaigns=commercial&&env.getProperty("crm.campaign.audience.enabled",Boolean.class,false);
        routingAdmin=commercial&&env.getProperty("crm.routing.admin.enabled",Boolean.class,false);
        readWorkspaces=commercial&&env.getProperty("crm.commercial.read-workspaces.enabled",Boolean.class,false);
        proposalLab=env.getProperty("crm.proposal.enabled",Boolean.class,false);
        if(proposalLab&&(!dev||!commercial||env.getProperty("crm.local-operational.enabled",Boolean.class,false)||Arrays.asList(env.getActiveProfiles()).contains("local-operational")))throw new IllegalStateException("Proposal laboratory only");
        csrfKey=secret(env,"crm.api.csrf-key"); rateKey=secret(env,"crm.api.rate-key"); cursorKey=secret(env,"crm.api.cursor-key");
        if(Arrays.equals(csrfKey,rateKey)||Arrays.equals(csrfKey,cursorKey)||Arrays.equals(rateKey,cursorKey))
            throw new IllegalStateException("Separate keys required");
    }
    private static byte[] secret(Environment env,String property) {
        try {
            byte[] value=Base64.getDecoder().decode(env.getRequiredProperty(property));
            if(value.length<32) throw new IllegalArgumentException();
            return value;
        } catch(RuntimeException ex) { throw new IllegalStateException("Missing or invalid API secret"); }
    }
    @Bean @ConditionalOnMissingBean(Clock.class) Clock crmClock() { return Clock.systemUTC(); }
    @Bean IdentityCursor commercialCursor(){return new IdentityCursor(cursorKey);}
    @Bean("crmApiJson") ObjectMapper crmApiJson() { return JsonMapper.builder().build(); }
    @Bean LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource ds) {
        var f=new LocalContainerEntityManagerFactoryBean(); f.setDataSource(ds);
        f.setPackagesToScan("com.atlantic.crm.identity","com.atlantic.crm.auth");
        f.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        f.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate","hibernate.jdbc.time_zone","UTC"));
        return f;
    }
    @Bean JpaTransactionManager transactionManager(EntityManagerFactory emf,DataSource ds) {
        var tm=new JpaTransactionManager(emf); tm.setDataSource(ds); return tm;
    }
    @Bean JdbcTemplate crmJdbc(DataSource ds) { return new JdbcTemplate(ds); }
    @Bean JdbcIdentityAudit identityAudit(JdbcTemplate jdbc,@Qualifier("crmApiJson") ObjectMapper json) {
        return new JdbcIdentityAudit(jdbc,json);
    }
    @Bean JdbcIdempotency identityIdempotency(JdbcTemplate jdbc) { return new JdbcIdempotency(jdbc); }
    @Bean JdbcAuthRepository authRepository(JdbcTemplate jdbc,org.springframework.beans.factory.ObjectProvider<com.atlantic.crm.proposal.ProposalPolicy> provider) {
        if(!proposalLab)return new JdbcAuthRepository(jdbc);
        var policy=provider.getObject();return new JdbcAuthRepository(jdbc,(role,cap,teams)->com.atlantic.crm.proposal.ProposalLabConfig.projected(policy,role,cap,teams));
    }
    @Bean AuthTransactions authTransactions(JpaTransactionManager tm,IdentityPorts.Audit audit,Clock clock) {
        return new AuthTransactions(tm,audit,clock);
    }
    @Bean AuthHttpSecurity authHttpSecurity(Clock clock) { return new AuthHttpSecurity(origin,dev,csrfKey,clock); }
    // Requires the orchestrator-approved A104 facade (67560c1); no alternate CSRF implementation.
    @Bean SessionMutationVerifier sessionMutationVerifier(AuthHttpSecurity http) { return http::validateSessionMutation; }
    @Bean AuthRateLimiter authRateLimiter(Clock clock) { return new AuthRateLimiter(clock,rateKey); }
    @Bean Argon2idPasswords argon2idPasswords() { return new Argon2idPasswords(); }
    @Bean AuthSessionService authSessionService(JdbcAuthRepository repo,AuthTransactions tx,Clock clock) {
        return new AuthSessionService(repo,tx,clock);
    }
    @Bean AuthLoginService authLoginService(JdbcAuthRepository repo,AuthTransactions tx,Argon2idPasswords passwords,AuthRateLimiter rate,Clock clock) {
        return new AuthLoginService(repo,tx,passwords,rate,clock);
    }
    @Bean AuthIdentitySessions identitySessions(AuthSessionService sessions,AuthHttpSecurity http) {
        return new AuthIdentitySessions(sessions,http);
    }
    @Bean JpaIdentityRepository identityRepository(EntityManagerFactory emf) {
        return new JpaIdentityRepository(SharedEntityManagerCreator.createSharedEntityManager(emf));
    }
    @Bean IdentityService identityService(JpaIdentityRepository repo,IdentityPorts.Sessions sessions,IdentityPorts.Idempotency receipts,
            IdentityPorts.Audit audit,Clock clock,@Qualifier("crmApiJson") ObjectMapper json,JpaTransactionManager tm) {
        return new IdentityService(repo,sessions,receipts,audit,new IdentityCursor(cursorKey),clock,json,tm);
    }
    @Bean ApiProblems apiProblems(@Qualifier("crmApiJson") ObjectMapper json) { return new ApiProblems(json); }
    @Bean ApiDenials apiDenials(IdentityPorts.Audit audit,ApiProblems problems,JpaTransactionManager tm,Clock clock) {
        return new ApiDenials(audit,problems,tm,clock);
    }
    @Bean CorsConfigurationSource crmCorsConfiguration() {
        var cors=new CorsConfiguration();
        cors.setAllowedOrigins(List.of(origin.toASCIIString())); cors.setAllowCredentials(true);
        cors.setAllowedMethods(List.of("GET","POST","PUT","PATCH","DELETE","OPTIONS"));
        cors.setAllowedHeaders(List.of("Content-Type","X-CSRF-Token","Idempotency-Key"));
        cors.setExposedHeaders(List.of("Retry-After")); cors.setMaxAge(300L);
        var source=new UrlBasedCorsConfigurationSource(); source.registerCorsConfiguration("/api/v1/**",cors); return source;
    }
    @Bean @Order(1)
    SecurityFilterChain apiSecurityFilterChain(HttpSecurity http,AuthIdentitySessions sessions,SessionMutationVerifier verifier,
            ApiDenials denials,@Qualifier("crmCorsConfiguration") CorsConfigurationSource cors) throws Exception {
        // CSRF is performed by A104 auth controller and its required verifier for other mutations.
        return http.securityMatcher("/api/v1/**")
            .cors(c->c.configurationSource(cors))
            .csrf(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable).formLogin(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable).requestCache(AbstractHttpConfigurer::disable)
            .securityContext(c->c.securityContextRepository(new NullSecurityContextRepository()))
            .sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(e->e.authenticationEntryPoint((req,res,ex)->denials.reject(res,401,null,"API_SESSION_REQUIRED"))
                .accessDeniedHandler((req,res,ex)->{
                    var a=org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
                    denials.reject(res,403,a!=null&&a.getPrincipal() instanceof IdentityPorts.Principal p?p:null,"API_ROUTE_DENIED");
                }))
            .addFilterBefore(new ApiOriginFilter(cors,denials),CorsFilter.class)
            .addFilterBefore(new ApiSessionFilter(sessions,verifier,denials),AnonymousAuthenticationFilter.class)
            .addFilterAfter(new ApiBodyLimitFilter(denials),ApiSessionFilter.class)
            .authorizeHttpRequests(a->{
                if(commercial){
                    a.requestMatchers(HttpMethod.GET,"/api/v1/notices","/api/v1/notices/history","/api/v1/customers/{id}/last-purchase").authenticated();
                    a.requestMatchers(HttpMethod.POST,"/api/v1/notices").authenticated();
                }
                if(imports)a.requestMatchers(HttpMethod.POST,"/api/v1/lead-imports/preview","/api/v1/lead-imports").authenticated();
                if(readWorkspaces){
 a.requestMatchers(HttpMethod.GET,"/api/v1/customers/{id}/equipment","/api/v1/customers/{id}/equipment/{equipment}/history","/api/v1/leads","/api/v1/leads/queue","/api/v1/leads/assignees","/api/v1/leads/{id}","/api/v1/leads/{id}/history").authenticated();
 a.requestMatchers(HttpMethod.POST,"/api/v1/customers/{id}/equipment").authenticated();
 a.requestMatchers(HttpMethod.PUT,"/api/v1/customers/{id}/equipment/{equipment}","/api/v1/leads/{id}/classification","/api/v1/leads/{id}/assignee","/api/v1/leads/{id}/claim","/api/v1/leads/{id}/transfer").authenticated();
}
                  if(routingAdmin){
                    a.requestMatchers(HttpMethod.GET,"/api/v1/routing/calendar","/api/v1/routing/alerts").authenticated();
                    a.requestMatchers(HttpMethod.PUT,"/api/v1/routing/calendar").authenticated();
                }
                if(campaigns){
                    a.requestMatchers(HttpMethod.GET,"/api/v1/campaigns","/api/v1/campaigns/teams","/api/v1/campaigns/{id}","/api/v1/campaigns/{id}/opportunities","/api/v1/campaigns/{id}/conversions").authenticated();
                    a.requestMatchers(HttpMethod.POST,"/api/v1/campaigns").authenticated();
                    a.requestMatchers(HttpMethod.PATCH,"/api/v1/campaigns/{id}").authenticated();
                    a.requestMatchers(HttpMethod.PUT,"/api/v1/campaigns/{id}/opportunities/{opportunity}").authenticated();
                }
                if(aftersales){
                    a.requestMatchers(HttpMethod.GET,"/api/v1/aftersales","/api/v1/aftersales/{id}","/api/v1/aftersales/{id}/history","/api/v1/commercial/synthetic-sales").authenticated();
                    a.requestMatchers(HttpMethod.POST,"/api/v1/aftersales").authenticated();
                    a.requestMatchers(HttpMethod.PATCH,"/api/v1/aftersales/{id}").authenticated();
                    a.requestMatchers(HttpMethod.PUT,"/api/v1/aftersales/{id}/state","/api/v1/aftersales/{id}/responsible","/api/v1/aftersales/{id}/tracking").authenticated();
                }
                if(visits){
                    a.requestMatchers(HttpMethod.GET,"/api/v1/visits","/api/v1/visits/{id}","/api/v1/visits/{id}/history","/api/v1/commercial/visit-customers").authenticated();
                    a.requestMatchers(HttpMethod.POST,"/api/v1/visits").authenticated();
                    a.requestMatchers(HttpMethod.PUT,"/api/v1/visits/{id}","/api/v1/visits/{id}/state").authenticated();
                }
                if(opportunities||tasks||imports||visits||aftersales)a.requestMatchers(HttpMethod.GET,"/api/v1/commercial/assignees").authenticated();
                if(proposalLab){
                    a.requestMatchers(HttpMethod.GET,"/api/v1/proposals","/api/v1/proposals/{id}","/api/v1/proposals/{id}/history","/api/v1/proposals/{id}/revisions/{revision}","/api/v1/proposals/{id}/revisions/{revision}/document","/api/v1/proposals/{id}/simulations","/api/v1/proposals/{id}/destinations","/api/v1/proposals/{id}/dispatches").authenticated();
                    a.requestMatchers(HttpMethod.POST,"/api/v1/proposals","/api/v1/proposals/{id}/revisions","/api/v1/proposals/{id}/simulations","/api/v1/proposals/{id}/dispatches").authenticated();
                    a.requestMatchers(HttpMethod.PUT,"/api/v1/proposals/{id}/state","/api/v1/proposals/{id}/acceptance").authenticated();
                }
                if(opportunities){
                    a.requestMatchers(HttpMethod.GET,"/api/v1/opportunities","/api/v1/opportunities/{id}","/api/v1/opportunities/{id}/history").authenticated();
                    a.requestMatchers(HttpMethod.POST,"/api/v1/opportunities").authenticated();
                    a.requestMatchers(HttpMethod.PATCH,"/api/v1/opportunities/{id}").authenticated();
                    a.requestMatchers(HttpMethod.PUT,"/api/v1/opportunities/{id}/stage","/api/v1/opportunities/{id}/outcome","/api/v1/opportunities/{id}/assignee","/api/v1/opportunities/{id}/links").authenticated();
                }
                if(tasks){
                    a.requestMatchers(HttpMethod.GET,"/api/v1/tasks","/api/v1/tasks/{id}","/api/v1/tasks/{id}/history").authenticated();
                    a.requestMatchers(HttpMethod.POST,"/api/v1/tasks","/api/v1/tasks/{id}/complete","/api/v1/tasks/{id}/cancel").authenticated();
                    a.requestMatchers(HttpMethod.PUT,"/api/v1/tasks/{id}").authenticated();
                }
                if(customers){a.requestMatchers(HttpMethod.GET,"/api/v1/customers","/api/v1/customers/{id}","/api/v1/commercial/assignees").authenticated();a.requestMatchers(HttpMethod.POST,"/api/v1/customers").authenticated();}
                a.requestMatchers(HttpMethod.GET,"/api/v1/auth/csrf").permitAll()
                .requestMatchers(HttpMethod.POST,"/api/v1/auth/login","/api/v1/auth/logout").permitAll()
                .requestMatchers(HttpMethod.GET,"/api/v1/auth/me","/api/v1/auth/sessions","/api/v1/users","/api/v1/users/{id}",
                    "/api/v1/roles","/api/v1/teams","/api/v1/sellers").authenticated()
                .requestMatchers(HttpMethod.POST,"/api/v1/auth/renew","/api/v1/users","/api/v1/teams","/api/v1/sellers",
                    "/api/v1/users/{id}/sessions/revoke").authenticated()
                .requestMatchers(HttpMethod.PATCH,"/api/v1/users/{id}","/api/v1/teams/{id}","/api/v1/sellers/{id}").authenticated()
                .requestMatchers(HttpMethod.PUT,"/api/v1/users/{id}/role","/api/v1/teams/{id}/members").authenticated()
                .requestMatchers(HttpMethod.DELETE,"/api/v1/auth/sessions/{id}").authenticated()
                .anyRequest().denyAll();}).build();
    }
}
