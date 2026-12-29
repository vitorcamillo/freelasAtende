package com.freelasatende.util;

import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.TipoAcaoPendente;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

public final class TomLance99 {
    private static final Pattern TERMOS = Pattern.compile(
        "(?Ui)\\b(?:sistemas?|testes?|valida[çc](?:[ãa]o|[õo]es)|autom[áa]tic[oa]s?|automatizad[oa]s?|automaticamente)\\b");
    private static final Pattern ROBO = Pattern.compile(
        "(?U)\\b(?:(?:mensagem|resposta|texto|proposta|lance|oferta) "
            + "(?:(?:que|foi|e|sera|aqui|esta sendo|totalmente|por(?: um)?(?: sistema)?|robo"
            + "|(?<=(?:gerad|enviad|criad|escrit|redigid)[oa] |\\be |\\bfoi |\\bsera )de (?:forma|modo|maneira)"
            + "|gerad[oa]|enviad[oa]|criad[oa]|escrit[oa]|redigid[oa]) ){0,3}"
            + "(?:automatic[oa]|automatizad[oa]|automaticamente|de teste|de validacao|do sistema|pelo sistema)"
            + "|(?:sou|(?:isso|isto|este|esta|aqui) e) (?:(?:um|uma|o|a) )?"
            + "(?:sistema|teste|automatic[oa]|automatizad[oa])"
            + "|sou (?:(?:um|uma|o|a) )?(?:\\w+ ){1,2}(?:automatic[oa]|automatizad[oa])"
            + "|automaticamente (?:esta|essa|a) (?:proposta|mensagem|resposta))\\b");

    private TomLance99() {}

    public static String paraAvaliar(PlataformaFreela plataforma, TipoAcaoPendente tipo, String texto) {
        return plataforma == PlataformaFreela.FREELAS_99 && tipo == TipoAcaoPendente.ENVIAR_PROPOSTA
            ? semTermosDoProjeto(texto) : texto;
    }

    public static String semTermosDoProjeto(String texto) {
        if (texto == null) {
            return null;
        }
        String nfc = Normalizer.normalize(texto, Normalizer.Form.NFC);
        String simples = Normalizer.normalize(nfc, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT).replaceAll("(?U)[\\s,:–—-]+", " ");
        // "automaticamente" nao esta na lista comum da trava; aqui vira um termo que ela barra, so no lance.
        return ROBO.matcher(simples).find() ? nfc.replaceAll("(?Ui)\\bautomaticamente\\b", "automatico") : TERMOS.matcher(nfc).replaceAll("x");
    }
}
