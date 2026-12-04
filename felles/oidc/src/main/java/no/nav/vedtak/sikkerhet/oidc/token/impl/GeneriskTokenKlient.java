package no.nav.vedtak.sikkerhet.oidc.token.impl;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import no.nav.vedtak.exception.TekniskException;
import no.nav.vedtak.klient.http.ProxyProperty;
import no.nav.vedtak.mapper.json.DefaultJsonMapper;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectReader;

public class GeneriskTokenKlient {

    private GeneriskTokenKlient() {
    }

    private static final Logger LOG = LoggerFactory.getLogger(GeneriskTokenKlient.class);

    private static final ObjectReader READER = DefaultJsonMapper.getJsonMapper().readerFor(OidcTokenResponse.class);

    public static OidcTokenResponse hentTokenRetryable(HttpClient client, HttpRequest request, int retries) {
        int i = retries;
        while (i-- > 0) {
            try {
                return hentToken(client, request);
            } catch (TekniskException e) {
                LOG.info("Feilet {}. gang ved henting av token. Prøver på nytt", retries - i, e);
            }
        }
        return hentToken(client, request);
    }


    private static OidcTokenResponse hentToken(HttpClient client, HttpRequest request) {
        try {
            var response = client.send(request, HttpResponse.BodyHandlers.ofString(UTF_8));
            if (response == null || response.body() == null || !responskode2xx(response)) {
                throw new TekniskException("F-157385", "Kunne ikke hente token");
            }
            return READER.readValue(response.body());
        } catch (JacksonException e) {
            throw new TekniskException("F-208314", "Kunne ikke deserialisere objekt til JSON", e);
        } catch (IOException e) {
            throw new TekniskException("F-432937", "IOException ved kommunikasjon med server", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TekniskException("F-432938", "InterruptedException ved henting av token", e);
        }
    }

    private static boolean responskode2xx(HttpResponse<String> response) {
        var status = response.statusCode();
        return status >= 200 && status < 300;
    }

    /**
     * Lager en HttpClient uten proxy for tokenkall. Klienten skal gjenbrukes av kalleren, ikke lages per kall.
     */
    public static HttpClient lagHttpClient() {
        return lagHttpClient(null);
    }

    /**
     * Lager en HttpClient for tokenkall. Klienten skal gjenbrukes av kalleren, ikke lages per kall.
     */
    public static HttpClient lagHttpClient(URI proxy) {
        return HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(2))
            .proxy(ProxyProperty.getProxySelector(proxy))
            .build();
    }

}
