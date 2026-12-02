package no.nav.vedtak.feil;

import jakarta.validation.constraints.NotNull;

/**
 * @param navn JSON-sti til feltet, relativt til objektet feilen gjelder (f.eks. "perioder[2].fom")
 * @param kode identifiserer objektet feilen gjelder når forespørselen inneholder flere, f.eks. elementene i en liste
 */
public record FeltFeilDto(@NotNull String navn, @NotNull String melding, String kode) {

    public FeltFeilDto(String navn, String melding) {
        this(navn, melding, null);
    }

    public FeltFeilDto medKode(String kode) {
        return new FeltFeilDto(navn, melding, kode);
    }
}
