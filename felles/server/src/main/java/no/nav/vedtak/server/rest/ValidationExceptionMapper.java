package no.nav.vedtak.server.rest;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;

import no.nav.vedtak.feil.Feilkode;
import no.nav.vedtak.feil.FeltFeilDto;
import no.nav.vedtak.log.util.LoggerUtils;

public class ValidationExceptionMapper implements ExceptionMapper<ConstraintViolationException> {

    private static final Set<ElementKind> ROT_NODER = EnumSet.of(ElementKind.METHOD, ElementKind.CONSTRUCTOR, ElementKind.PARAMETER,
        ElementKind.CROSS_PARAMETER, ElementKind.RETURN_VALUE);

    @Override
    public Response toResponse(ConstraintViolationException exception) {
        RestServerFeilUtils.ensureCallId();
        var feilmelding = getFeilmeldingTekst(exception);
        RestServerFeilUtils.loggWarning(feilmelding);
        if (RestSecureLogFeature.erSikkerloggEnabled()) {
            RestSecureLogFeature.sikkerloggWarning(String.format("%s - input %s", feilmelding, getInputs(exception)));
        }
        var feltFeil = exception.getConstraintViolations().stream().map(this::tilFeltFeil).distinct().toList();
        return RestServerFeilUtils.responseFra(Response.Status.BAD_REQUEST, Feilkode.VALIDERING, feilmelding, feltFeil);
    }

    /**
     * Overstyr for å sette {@link FeltFeilDto#kode()} eller gjøre stien relativ til et objekt inne i forespørselen.
     */
    protected FeltFeilDto tilFeltFeil(ConstraintViolation<?> violation) {
        var noder = noder(violation.getPropertyPath());
        var noderIForespørsel = noder.stream().dropWhile(n -> ROT_NODER.contains(n.getKind())).toList();
        return new FeltFeilDto(sti(noderIForespørsel), violation.getMessage());
    }

    protected static List<Path.Node> noder(Path path) {
        return path == null ? List.of() : StreamSupport.stream(path.spliterator(), false).toList();
    }

    /**
     * Lager JSON-sti som "perioder[2].fom". Indeksen på første node hører til beholderen utenfor stien, og tas ikke med.
     * Nøkler i map tas ikke med, siden de kan være vilkårlig input.
     */
    protected static String sti(List<Path.Node> noder) {
        var sti = new StringBuilder();
        for (var node : noder) {
            if (node.isInIterable() && !sti.isEmpty()) {
                sti.append('[').append(node.getIndex() != null ? node.getIndex() : "").append(']');
            }
            if (node.getKind() != ElementKind.CONTAINER_ELEMENT && node.getName() != null) {
                if (!sti.isEmpty()) {
                    sti.append('.');
                }
                sti.append(node.getName());
            }
        }
        return sti.toString();
    }

    public static String getFeilmeldingTekst(ConstraintViolationException exception) {
        var feilTekst = getLoggTekst(exception);
        return String.format("Valideringsfeil for felt %s.", feilTekst);
    }

    private static String getLoggTekst(ConstraintViolationException exception) {
        return getFeltFeil(exception).stream()
            .map(f -> f.navn() + ": " + f.melding())
            .collect(Collectors.joining(", "));
    }

    private static Set<FeltFeil> getFeltFeil(ConstraintViolationException exception) {
        return exception.getConstraintViolations()
            .stream()
            .map(ValidationExceptionMapper::getFeltFeil)
            .collect(Collectors.toSet());
    }

    // Hvis du vil ta med constraintViolation.getInvalidValue() - så vask teksten for å unngå logg-injeksjon (se testcase)
    private static FeltFeil getFeltFeil(ConstraintViolation<?> constraintViolation) {
        var root = Optional.ofNullable(constraintViolation.getRootBeanClass())
            .map(Class::getSimpleName)
            .map(ValidationExceptionMapper::utenCdiProxySuffix)
            .map(rbn -> rbn.concat("."))
            .orElse("");
        var field = Optional.ofNullable(constraintViolation.getPropertyPath()).map(Path::toString).orElse("null");
        return new FeltFeil(root + field, constraintViolation.getMessage());
    }

    // Weld: client proxy (WeldClientProxy) og intercepted subclass (WeldSubclass)
    static String utenCdiProxySuffix(String klassenavn) {
        var idx = klassenavn.indexOf("$Proxy$");
        return idx < 0 ? klassenavn : klassenavn.substring(0, idx);
    }

    private record FeltFeil(String navn, String melding) {}

    public static Set<String> getInputs(ConstraintViolationException exception) {
        return exception.getConstraintViolations()
            .stream()
            .map(ConstraintViolation::getInvalidValue)
            .filter(Objects::nonNull)
            .map(Object::toString)
            .map(LoggerUtils::removeLineBreaks)
            .collect(Collectors.toSet());
    }

}
