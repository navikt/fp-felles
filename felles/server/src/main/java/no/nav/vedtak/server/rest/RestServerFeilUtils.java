package no.nav.vedtak.server.rest;

import java.net.HttpURLConnection;
import java.util.List;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import no.nav.vedtak.exception.VLException;
import no.nav.vedtak.exception.VLLogLevel;
import no.nav.vedtak.exception.ValideringException;
import no.nav.vedtak.feil.FeilDto;
import no.nav.vedtak.feil.Feilkode;
import no.nav.vedtak.feil.FeltFeilDto;
import no.nav.vedtak.log.mdc.MDCOperations;
import no.nav.vedtak.log.util.LoggerUtils;
import no.nav.vedtak.sikkerhet.kontekst.KontekstHolder;

/*
 * Hjelpemetoder for logging og håndtering av feil i REST-laget
 * - logging av feil eller melding (evt med årsak)
 * - utledning av Response - hele eller elementer (status, FeilDto)
 */
public class RestServerFeilUtils {

    private static final Logger LOG = LoggerFactory.getLogger(RestServerFeilUtils.class);
    private static final int MAKS_STI_LENGDE = 200;

    private RestServerFeilUtils() {
    }

    public static void ensureCallId() {
        if (MDCOperations.getCallId() == null) {
            MDCOperations.putCallId();
        }
    }

    public static void loggFeil(Throwable feil) {
        var logLevel = feil instanceof VLException vlFeil ? vlFeil.getLogLevel() : VLLogLevel.WARN;
        var feilmelding = getFeilmelding(feil);
        var melding = String.format("Fikk uventet feil: %s.", feilmelding);
        if (logLevel == null || VLLogLevel.WARN.equals(logLevel)) {
            LOG.warn(melding, feil);
            if (RestSecureLogFeature.erSikkerloggEnabled()) {
                var sikkermelding = String.format("Fikk uventet feil for bruker %s: %s.", KontekstHolder.getKontekst().getUid(), feilmelding);
                RestSecureLogFeature.sikkerloggWarning(sikkermelding);
            }
        } else if (VLLogLevel.INFO.equals(logLevel)) {
            LOG.info(melding, feil);
        }
    }

    /**
     * Kall mot en sti uten ressurs (typisk skannere, utdaterte klienter eller relative lenker i dokumenter).
     * Logges på info uten stacktrace. Stien er vilkårlig input og saneres før logging.
     */
    public static void loggUkjentSti(String metode, String sti) {
        if (LOG.isInfoEnabled()) {
            LOG.info("Ukjent sti: {} {}", LoggerUtils.removeLineBreaks(metode), sanerSti(sti));
        }
    }

    static String sanerSti(String sti) {
        return LoggerUtils.limit(LoggerUtils.maskDigitSequences(LoggerUtils.removeLineBreaks(sti)), MAKS_STI_LENGDE);
    }

    public static void loggWarning(String loggmelding) {
        LOG.warn(loggmelding);
    }

    public static void loggWarning(String loggmelding, Throwable cause) {
        LOG.warn(loggmelding, cause);
    }

    public static Response responseFra(Throwable feil) {
        return responseFra(getStatusCode(feil), getFeilkode(feil), getFeilmelding(feil));
    }

    public static Response responseFra(Throwable feil, String feilmelding) {
        if (feil instanceof ValideringException valideringsfeil) {
            var status = getStatusCode(feil);
            ensureCallId();
            return Response.status(status)
                .entity(new FeilDto(status, getFeilkode(feil), feilmelding, MDCOperations.getCallId(), valideringsfeil.getFeltFeil()))
                .type(MediaType.APPLICATION_JSON)
                .build();
        }
        return responseFra(getStatusCode(feil), getFeilkode(feil), feilmelding);
    }

    public static Response responseFra(Response.Status status, Feilkode feilkode, String feilmelding) {
        return Response.status(status)
            .entity(feilDto(status.getStatusCode(), feilkode.name(), feilmelding))
            .type(MediaType.APPLICATION_JSON)
            .build();
    }

    public static Response responseFra(Response.Status status, Feilkode feilkode, String feilmelding, List<FeltFeilDto> feltFeil) {
        ensureCallId();
        return Response.status(status)
            .entity(new FeilDto(status.getStatusCode(), feilkode.name(), feilmelding, MDCOperations.getCallId(), feltFeil))
            .type(MediaType.APPLICATION_JSON)
            .build();
    }

    public static Response responseFra(int status, Feilkode feilkode, String feilmelding) {
        return Response.status(status)
            .entity(feilDto(status, feilkode.name(), feilmelding))
            .type(MediaType.APPLICATION_JSON)
            .build();
    }

    public static Response responseFra(int status, String feilkode, String feilmelding) {
        return Response.status(status)
            .entity(feilDto(status, feilkode, feilmelding))
            .type(MediaType.APPLICATION_JSON)
            .build();
    }

    public static FeilDto feilDto(int status, String feilkode, String feilmelding) {
        ensureCallId();
        return new FeilDto(status, feilkode, feilmelding, MDCOperations.getCallId());
    }

    public static boolean internFeil(Throwable feil) {
        return HttpURLConnection.HTTP_INTERNAL_ERROR == getStatusCode(feil);
    }

    public static int getStatusCode(Throwable feil) {
        return switch (feil) {
            case WebApplicationException wae -> wae.getResponse().getStatus();
            case VLException vlFeil -> vlFeil.getStatusCode();
            default -> Response.Status.INTERNAL_SERVER_ERROR.getStatusCode();
        };
    }

    public static String getFeilkode(Throwable feil) {
        return feil instanceof VLException vlFeil ? vlFeil.getFeilkode() : Feilkode.GENERELL.name();
    }

    public static String getFeilmelding(Throwable feil) {
        var input = feil.getMessage();
        return input != null ? LoggerUtils.removeLineBreaks(input) : "";
    }

}
