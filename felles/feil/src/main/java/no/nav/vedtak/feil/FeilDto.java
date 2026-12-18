package no.nav.vedtak.feil;

import java.util.List;

import jakarta.validation.constraints.NotNull;

/*
 * FunksjonellException bør gi både feilmelding og løsningsforslag i teksten.
 * IntegrasjonsException vil ha satt statuscode + kilde-feil i getFeil.
 * Diskutere om pass-on av status og/eller kildemelding
 */
public record FeilDto(@NotNull Integer status,
                      @NotNull String feilkode,
                      @NotNull String feilmelding,
                      @NotNull String callId,
                      List<FeltFeilDto> feltFeil) {
    public FeilDto {
        if (feilkode == null || feilmelding == null || callId == null || status == null) {
            throw new IllegalArgumentException("Status, feilkode, feilmelding, callId kan ikke være null");
        }
        feltFeil = feltFeil == null || feltFeil.isEmpty() ? null : List.copyOf(feltFeil);
    }

    public FeilDto(Integer status, String feilkode, String feilmelding, String callId) {
        this(status, feilkode, feilmelding, callId, null);
    }

}
