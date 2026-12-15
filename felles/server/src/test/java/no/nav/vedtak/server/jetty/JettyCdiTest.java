package no.nav.vedtak.server.jetty;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.annotation.PreDestroy;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InterceptorBinding;
import jakarta.interceptor.InvocationContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.Application;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.EntityPart;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.jetty.server.ServerConnector;
import org.junit.jupiter.api.Test;

import no.nav.vedtak.server.rest.AuthenticationFilter;
import no.nav.vedtak.server.rest.FpRestJacksonFeature;
import no.nav.vedtak.sikkerhet.jaxrs.UtenAutentisering;

class JettyCdiTest {

    @Test
    void injectsAndInterceptsRestResourceAndDestroysRequest() throws Exception {
        Greeting.DESTROYED = new CountDownLatch(1);
        GreetingInterceptor.INVOCATIONS.set(0);
        ResourceInfoFilter.LAST_METHOD.set(null);
        var server = JettyServerBuilder.builder().port(0).contextPath("/test")
            .registerRestApp("/api", RestApp.class)
            .registerRestApp("/forvaltning", SecondRestApp.class)
            .build();
        try (var client = HttpClient.newHttpClient()) {
            server.start();
            var port = ((ServerConnector) server.getConnectors()[0]).getLocalPort();
            var base = "http://localhost:" + port + "/test/api";
            var secondBase = "http://localhost:" + port + "/test/forvaltning";

            // 1. CDI @Inject + interceptor + @Inject HttpServletRequest + @Context ResourceInfo in filter
            var response = client.send(HttpRequest.newBuilder(URI.create(base + "/greeting")).build(),
                HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).isEqualTo("hello:/test/api/greeting");
            assertThat(GreetingInterceptor.INVOCATIONS.get()).isEqualTo(1);
            assertThat(ResourceInfoFilter.LAST_METHOD.get()).isEqualTo("hello");
            assertThat(Greeting.DESTROYED.await(5, TimeUnit.SECONDS)).isTrue();

            // 2. GeneralRestExceptionMapper with @Context UriInfo + @Context Request on unknown path
            var notFound = client.send(HttpRequest.newBuilder(URI.create(base + "/does-not-exist")).build(),
                HttpResponse.BodyHandlers.ofString());
            assertThat(notFound.statusCode()).isEqualTo(404);
            assertThat(notFound.body()).contains("GENERELL");

            // 3. ValidationExceptionMapper without BV_SEND_ERROR_IN_RESPONSE
            var invalid = client.send(HttpRequest.newBuilder(URI.create(base + "/greeting/validated")).build(),
                HttpResponse.BodyHandlers.ofString());
            assertThat(invalid.statusCode()).isEqualTo(400);
            assertThat(invalid.body()).contains("VALIDERING");

            // 4. Multipart EntityPart via @FormParam
            var boundary = "----TestBoundary";
            var multipartBody = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"vedlegg\"; filename=\"test.pdf\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n"
                + "pdf-bytes\r\n"
                + "--" + boundary + "--\r\n";
            var upload = client.send(HttpRequest.newBuilder(URI.create(base + "/greeting/upload"))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofString(multipartBody, StandardCharsets.UTF_8))
                .build(), HttpResponse.BodyHandlers.ofString());
            assertThat(upload.statusCode()).isEqualTo(200);
            assertThat(upload.body()).isEqualTo("test.pdf:pdf-bytes");

            // 5. Second RS Application sharing AuthenticationFilter and GeneralRestExceptionMapper (@Context per app)
            var secondOk = client.send(HttpRequest.newBuilder(URI.create(secondBase + "/status")).build(),
                HttpResponse.BodyHandlers.ofString());
            assertThat(secondOk.statusCode()).isEqualTo(200);
            assertThat(secondOk.body()).isEqualTo("ok");
            assertThat(ResourceInfoFilter.LAST_METHOD.get()).isEqualTo("status");

            var secondUnauth = client.send(HttpRequest.newBuilder(URI.create(secondBase + "/status/protected")).build(),
                HttpResponse.BodyHandlers.ofString());
            assertThat(secondUnauth.statusCode()).isEqualTo(401);
            assertThat(secondUnauth.body()).contains("Mangler token");

            var secondNotFound = client.send(HttpRequest.newBuilder(URI.create(secondBase + "/does-not-exist")).build(),
                HttpResponse.BodyHandlers.ofString());
            assertThat(secondNotFound.statusCode()).isEqualTo(404);
            assertThat(secondNotFound.body()).contains("GENERELL");
        } finally {
            server.stop();
        }
        assertThat(server.isStopped()).isTrue();
    }

    public static class RestApp extends Application {
        @Override
        public Set<Class<?>> getClasses() {
            return Set.of(GreetingResource.class, AuthenticationFilter.class, ResourceInfoFilter.class, FpRestJacksonFeature.class);
        }
    }

    public static class SecondRestApp extends Application {
        @Override
        public Set<Class<?>> getClasses() {
            return Set.of(SecondResource.class, AuthenticationFilter.class, ResourceInfoFilter.class, FpRestJacksonFeature.class);
        }
    }

    @Priority(Priorities.AUTHENTICATION + 1)
    public static class ResourceInfoFilter implements ContainerRequestFilter {
        static final AtomicReference<String> LAST_METHOD = new AtomicReference<>();

        @Context
        private ResourceInfo resourceInfo;

        @Override
        public void filter(ContainerRequestContext requestContext) {
            LAST_METHOD.set(resourceInfo.getResourceMethod().getName());
        }
    }

    @Path("/status")
    @RequestScoped
    public static class SecondResource {
        @GET
        @UtenAutentisering
        public String status() {
            return "ok";
        }

        @GET
        @Path("/protected")
        public String protectedStatus() {
            return "secret";
        }
    }

    @Path("/greeting")
    @RequestScoped
    @UtenAutentisering
    public static class GreetingResource {
        @Inject
        Greeting greeting;

        @Inject
        HttpServletRequest httpRequest;

        @GET
        public String hello() {
            return greeting.hello() + ":" + httpRequest.getRequestURI();
        }

        @GET
        @Path("/validated")
        public String validated(@QueryParam("q") @NotBlank String q) {
            return q;
        }

        @POST
        @Path("/upload")
        @Consumes(MediaType.MULTIPART_FORM_DATA)
        public String upload(@FormParam("vedlegg") EntityPart vedlegg) throws IOException {
            var content = new String(vedlegg.getContent().readAllBytes(), StandardCharsets.UTF_8);
            return vedlegg.getFileName().orElse("") + ":" + content;
        }
    }

    @RequestScoped
    public static class Greeting {
        static CountDownLatch DESTROYED = new CountDownLatch(1);

        @Checked
        public String hello() {
            return "hello";
        }

        @PreDestroy
        void destroy() {
            DESTROYED.countDown();
        }
    }

    @InterceptorBinding
    @Retention(RetentionPolicy.RUNTIME)
    @Target({ElementType.TYPE, ElementType.METHOD})
    public @interface Checked {}

    @Checked
    @Interceptor
    @Priority(Interceptor.Priority.APPLICATION)
    public static class GreetingInterceptor {
        static final AtomicInteger INVOCATIONS = new AtomicInteger();

        @AroundInvoke
        public Object intercept(InvocationContext context) throws Exception {
            INVOCATIONS.incrementAndGet();
            return context.proceed();
        }
    }
}
