package com.atlantic.crm.bootstrap;
import com.atlantic.crm.CrmApplication;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.security.core.userdetails.UserDetailsService;
import javax.sql.DataSource;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes=CrmApplication.class, webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class BootstrapIntegrationTest {
    @LocalServerPort int port;
    @Autowired ApplicationContext context;
    @Autowired Environment environment;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Test void healthIsPublicAndMinimal() throws Exception {
        var r = get("/actuator/health");
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.body()).contains("\"status\":\"UP\"").doesNotContain("components", "details");
        assertThat(r.headers().firstValue("set-cookie")).isEmpty();
    }
    @Test void businessRouteIsDenied() throws Exception {
        assertThat(get("/api/v1/customers").statusCode()).isEqualTo(401);
    }
    @Test void actuatorEnvironmentIsDenied() throws Exception {
        assertThat(get("/actuator/env").statusCode()).isEqualTo(401);
    }
    @Test void rootAndLoginAreDenied() throws Exception {
        assertThat(get("/").statusCode()).isEqualTo(401);
        assertThat(get("/login").statusCode()).isEqualTo(401);
    }
    @Test void basicCredentialsDoNotUnlockRoutes() throws Exception {
        var r = HttpRequest.newBuilder(uri("/api/v1/customers")).header("Authorization","Basic dXNlcjpwYXNzd29yZA==").GET().build();
        assertThat(client.send(r,HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
    }
    @Test void unsafeMethodsAreDenied() throws Exception {
        for (String path : new String[]{"/actuator/health","/api/v1/customers"}) {
            var r = HttpRequest.newBuilder(uri(path)).POST(HttpRequest.BodyPublishers.noBody()).build();
            assertThat(client.send(r,HttpResponse.BodyHandlers.ofString()).statusCode()).isIn(401,403);
        }
    }
    @Test void noDatabaseMigrationOrDefaultUser() {
        assertThat(context.getBeansOfType(DataSource.class)).isEmpty();
        assertThat(context.getBeansOfType(Flyway.class)).isEmpty();
        assertThat(context.getBeansOfType(UserDetailsService.class)).isEmpty();
        assertThat(environment.getProperty("spring.flyway.enabled",Boolean.class)).isFalse();
        assertThat(environment.getProperty("spring.sql.init.mode")).isEqualTo("never");
        assertThat(environment.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("none");
    }
    private HttpResponse<String> get(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(uri(path)).GET().build(),HttpResponse.BodyHandlers.ofString());
    }
    private URI uri(String path) { return URI.create("http://127.0.0.1:"+port+path); }
}
