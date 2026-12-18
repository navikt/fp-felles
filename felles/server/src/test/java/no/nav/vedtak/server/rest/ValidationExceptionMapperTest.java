package no.nav.vedtak.server.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;

import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.Test;

import no.nav.vedtak.feil.FeilDto;
import no.nav.vedtak.feil.Feilkode;
import no.nav.vedtak.feil.FeltFeilDto;

class ValidationExceptionMapperTest {

    private record SuperTestRec(@Valid CompTestRec comptestrec) {}

    private record CompTestRec(@Valid TestRec testrec) {}

    private record TestRec(@Min(10) int tall, @Pattern(regexp = "\\d{5}") String tekst) { }

    private record ListeRec(List<@Valid TestRec> elementer) {}

    static class Ressurs {
        public void lagre(@Valid ListeRec body) {
            // Bare for metodevalidering
        }
    }

    @Test
    void fjerner_weld_proxy_suffix() {
        assertThat(ValidationExceptionMapper.utenCdiProxySuffix("FooRestTjeneste$Proxy$_$$_WeldClientProxy")).isEqualTo("FooRestTjeneste");
        assertThat(ValidationExceptionMapper.utenCdiProxySuffix("FooRestTjeneste$Proxy$_$$_WeldSubclass")).isEqualTo("FooRestTjeneste");
        assertThat(ValidationExceptionMapper.utenCdiProxySuffix("FooDto")).isEqualTo("FooDto");
    }

    @Test
    void test_validerer_OK() {
        var dto = new TestRec(50, "55555");
        try (var respons = valider(dto)){
            assertThat(respons.getStatus()).isEqualTo(Response.Status.OK.getStatusCode());
            assertThat(respons.getEntity()).isNull();
        }
    }

    @Test
    void test_validerer_tallFeil() {
        var dto = new TestRec(5, "55555");
        try (var respons = valider(dto)){
            var feilene = (FeilDto) respons.getEntity();
            assertThat(feilene.feilkode()).isEqualTo(Feilkode.VALIDERING.name());
            assertThat(feilene.feilmelding()).contains("TestRec.tall");
            assertThat(feilene.feilmelding()).contains("greater than or equal to 10");
            assertThat(feilene.feltFeil()).extracting(FeltFeilDto::navn).containsExactly("tall");
        }
    }

    @Test
    void test_validerer_tekstFeil() {
        var dto = new SuperTestRec(new CompTestRec(new TestRec(25, "Logg<script>alert(1)</script>Slutt%0a%0d[ERROR]%20Wake%20up")));
        try (var respons = valider(dto)){
            assertThat(respons.getStatus()).isEqualTo(Response.Status.BAD_REQUEST.getStatusCode());
            var feilene = (FeilDto) respons.getEntity();
            assertThat(feilene.feilkode()).isEqualTo(Feilkode.VALIDERING.name());
            assertThat(feilene.feilmelding()).contains("SuperTestRec.comptestrec.testrec.tekst");
            assertThat(feilene.feltFeil()).extracting(FeltFeilDto::navn).containsExactly("comptestrec.testrec.tekst");
            assertThat(feilene.feilmelding()).contains("d{5}");
        }
    }

    @Test
    void test_validerer_multiFeil() {
        var dto = new TestRec(2, "EnHeltFeilTekst");
        try (var respons = valider(dto)){
            assertThat(respons.getStatus()).isEqualTo(Response.Status.BAD_REQUEST.getStatusCode());
            var feilene = (FeilDto) respons.getEntity();
            assertThat(feilene.feilkode()).isEqualTo(Feilkode.VALIDERING.name());
            assertThat(feilene.feilmelding()).contains("TestRec.tall");
            assertThat(feilene.feilmelding()).contains("TestRec.tekst");
            assertThat(feilene.feilmelding()).contains("d{5}");
            assertThat(feilene.feilmelding()).contains("greater than or equal to 10");
        }
    }

    @Test
    void feltfeil_har_sti_relativt_til_forespørselen() throws NoSuchMethodException {
        var body = new ListeRec(List.of(new TestRec(50, "55555"), new TestRec(5, "55555")));
        var metode = Ressurs.class.getMethod("lagre", ListeRec.class);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var violations = factory.getValidator().forExecutables().validateParameters(new Ressurs(), metode, new Object[]{body});
            try (var respons = new ValidationExceptionMapper().toResponse(new ConstraintViolationException(violations))) {
                var feilene = (FeilDto) respons.getEntity();
                assertThat(feilene.feltFeil()).extracting(FeltFeilDto::navn, FeltFeilDto::kode).containsExactly(tuple("elementer[1].tall", null));
            }
        }
    }

    private Response valider(Object roundTripped) {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            var violations = validator.validate(roundTripped);
            if (violations.isEmpty()) {
                return Response.ok().build();
            } else {
                var ex = new ConstraintViolationException(violations);
                return new ValidationExceptionMapper().toResponse(ex);
            }
        }
    }
}
