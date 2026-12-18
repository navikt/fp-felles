package no.nav.vedtak.exception;

import java.util.Collection;
import java.util.List;

import no.nav.vedtak.feil.Feilkode;
import no.nav.vedtak.feil.FeltFeilDto;

public class ValideringException extends FunksjonellException {

    private final List<FeltFeilDto> feltFeil;

    public ValideringException(String msg, Collection<FeltFeilDto> feltFeil) {
        super(null, msg);
        this.feltFeil = List.copyOf(feltFeil);
    }

    public List<FeltFeilDto> getFeltFeil() {
        return feltFeil;
    }

    @Override
    public String getFeilkode() {
        return Feilkode.VALIDERING.name();
    }

    @Override
    public VLLogLevel getLogLevel() {
        return VLLogLevel.NOLOG;
    }
}
