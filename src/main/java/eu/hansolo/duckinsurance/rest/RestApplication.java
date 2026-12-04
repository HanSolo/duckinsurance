package eu.hansolo.duckinsurance.rest;

import jakarta.ws.rs.ApplicationPath;
import jakarta.ws.rs.core.Application;

import org.eclipse.microprofile.openapi.annotations.OpenAPIDefinition;
import org.eclipse.microprofile.openapi.annotations.enums.SecuritySchemeType;
import org.eclipse.microprofile.openapi.annotations.info.Contact;
import org.eclipse.microprofile.openapi.annotations.info.Info;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.security.SecurityScheme;

import java.util.Set;

/** REST API under /api. Overriding getClasses() switches off scanning: every resource must be listed (step 1 of the workshop adds the MCP endpoint here). */
@OpenAPIDefinition(info = @Info(title = "DuckInsurance API", version = "1.0", description = "Insurance for ducks: owners, ducks, policies, claims and vets. Log in with HTTP Basic (demo users: admin, adjuster, customer).", contact = @Contact(name = "DuckInsurance demo")), security = @SecurityRequirement(name = "basicAuth"))
@SecurityScheme(securitySchemeName = "basicAuth", type = SecuritySchemeType.HTTP, scheme = "basic")
@ApplicationPath("/api")
public class RestApplication extends Application {

    @Override
    public Set<Class<?>> getClasses() {
        return Set.of(ClaimResource.class, CustomerResource.class, DuckResource.class, PolicyResource.class, StatsResource.class, VetResource.class, DomainExceptionMapper.class);
    }
}
