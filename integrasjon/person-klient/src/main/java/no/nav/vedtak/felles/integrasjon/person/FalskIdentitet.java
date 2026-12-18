package no.nav.vedtak.felles.integrasjon.person;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import no.nav.pdl.FalskIdentitetIdentifiserendeInformasjonResponseProjection;
import no.nav.pdl.FalskIdentitetResponseProjection;
import no.nav.pdl.FoedselsdatoResponseProjection;
import no.nav.pdl.HentPersonQueryRequest;
import no.nav.pdl.KjoennResponseProjection;
import no.nav.pdl.KjoennType;
import no.nav.pdl.NavnResponseProjection;
import no.nav.pdl.Person;
import no.nav.pdl.PersonResponseProjection;
import no.nav.pdl.PersonnavnResponseProjection;
import no.nav.vedtak.log.util.LoggerUtils;

public class FalskIdentitet {

    private static final Logger LOG = LoggerFactory.getLogger(FalskIdentitet.class);

    private static final String LAND_UKJENT = "XUK";
    private static final String LAND_UKJENT2 = "XXX";
    private static final String STATUS_OPPHØRT = "opphoert";
    private static final List<String> UKJENT_LAND = List.of(LAND_UKJENT);

    public record Informasjon(String rettIdent, String navn, LocalDate fødselsdato, List<String> statsborgerskap,
                              String fornavn, String mellomnavn, String etternavn,
                              KjoennType kjønn, String personstatus) {
    }

    private FalskIdentitet() {
    }

    public static Optional<Informasjon> finnFalskIdentitet(String ident, Persondata klient) {
        try {
            var query = new HentPersonQueryRequest();
            query.setIdent(ident);
            var projection = new PersonResponseProjection()
                .falskIdentitet(new FalskIdentitetResponseProjection().erFalsk().rettIdentitetErUkjent().rettIdentitetVedIdentifikasjonsnummer()
                    .rettIdentitetVedOpplysninger(new FalskIdentitetIdentifiserendeInformasjonResponseProjection().kjoenn().foedselsdato()
                        .personnavn(new PersonnavnResponseProjection().fornavn().mellomnavn().etternavn()).statsborgerskap()));

            var falskIdentitetPerson = klient.hentPerson(Persondata.Ytelse.FORELDREPENGER, query, projection);
            return lagFalskIdentitetInformasjon(falskIdentitetPerson, klient);
        } catch (Exception e) {
            LOG.warn("Falsk identitet: Feil ved oppslag", e);
            return Optional.empty();
        }
    }

    private static Optional<Informasjon> lagFalskIdentitetInformasjon(Person falskIdentitetPerson, Persondata klient) {
        if (falskIdentitetPerson.getFalskIdentitet() != null && falskIdentitetPerson.getFalskIdentitet().getErFalsk()) {
            var falskIdentitet = falskIdentitetPerson.getFalskIdentitet();
            // Falsk Identitet skal mangle personidentifikator, ha opphørt personstatus og kanskje informasjon i falskIdentitet
            if (Objects.equals(falskIdentitet.getRettIdentitetErUkjent(), Boolean.TRUE)) {
                return Optional.of(new Informasjon( null, "Falsk Identitet", null, UKJENT_LAND,
                    "Ukjent", null, "Navn", KjoennType.UKJENT, STATUS_OPPHØRT));
            } else if (falskIdentitet.getRettIdentitetVedIdentifikasjonsnummer() != null) {
                var rettIdent = LoggerUtils.partialMask(falskIdentitet.getRettIdentitetVedIdentifikasjonsnummer());
                LOG.warn("Falsk identitet: rettIdentitetVedIdentifikasjonsnummer {}", rettIdent);
                return rettIdentitetVedIdentifikasjonsnummer(falskIdentitet.getRettIdentitetVedIdentifikasjonsnummer(), klient);
            } else if (falskIdentitet.getRettIdentitetVedOpplysninger() != null) {
                return rettIdentitetVedOpplysninger(falskIdentitet.getRettIdentitetVedOpplysninger());
            }
        }
        return Optional.empty();
    }

    private static Optional<Informasjon> rettIdentitetVedOpplysninger(no.nav.pdl.FalskIdentitetIdentifiserendeInformasjon falskIdentitetInfo) {
        var kjønn = Optional.ofNullable(falskIdentitetInfo.getKjoenn()).orElse(KjoennType.UKJENT);
        var fnavn = PersonMappers.titlecaseNavn(falskIdentitetInfo.getPersonnavn().getFornavn());
        var mnavn = PersonMappers.titlecaseNavn(falskIdentitetInfo.getPersonnavn().getMellomnavn());
        var enavn = PersonMappers.titlecaseNavn(falskIdentitetInfo.getPersonnavn().getEtternavn());
        var navn = fnavn + PersonMappers.leftPad(mnavn) + PersonMappers.leftPad(enavn);
        var fødselsdato = Optional.ofNullable(falskIdentitetInfo.getFoedselsdato()).
            flatMap(PersonMappers::mapDato).orElse(null);
        var statsborgerskap = falskIdentitetInfo.getStatsborgerskap().stream()
            .filter(l -> !LAND_UKJENT.equals(l) && !LAND_UKJENT2.equals(l))
            .toList();
        var brukStatsborgerskap = statsborgerskap.isEmpty() ? UKJENT_LAND : statsborgerskap;
        return Optional.of(new Informasjon(null, navn, fødselsdato, brukStatsborgerskap,
            fnavn, mnavn, enavn, kjønn, STATUS_OPPHØRT));
    }

    private static Optional<Informasjon> rettIdentitetVedIdentifikasjonsnummer(String rettPersonIdent, Persondata klient) {
        var aktørId = hentAktørIdForRettPersonIdent(rettPersonIdent, klient);
        LOG.info("Falsk identitet: rettIdentitetVedIdentifikasjonsnummer aktørId {}", aktørId);
        var query = new HentPersonQueryRequest();
        query.setIdent(rettPersonIdent);
        var projection = new PersonResponseProjection()
            .navn(new NavnResponseProjection().fornavn().mellomnavn().etternavn())
            .foedselsdato(new FoedselsdatoResponseProjection().foedselsdato())
            .kjoenn(new KjoennResponseProjection().kjoenn());

        var rettIdentPerson = klient.hentPerson(Persondata.Ytelse.FORELDREPENGER, query, projection);

        var navn = PersonMappers.mapNavn(rettIdentPerson).orElse("Ukjent Navn");
        var fødselsdato = PersonMappers.mapFødselsdato(rettIdentPerson).orElse(LocalDate.now());
        var kjønn = PersonMappers.mapKjønn(rettIdentPerson);
        return Optional.of(new Informasjon(rettPersonIdent, navn, fødselsdato, List.of(), "", "", "", kjønn, "bosatt"));
    }

    private static Optional<String> hentAktørIdForRettPersonIdent(String rettPersonIdent, Persondata klient) {
        try {
            return klient.hentAktørIdForPersonIdent(rettPersonIdent, true);
        } catch (Exception _) {
            return Optional.empty();
        }
    }

}
