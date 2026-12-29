package com.freelasatende.service.impl;

import com.freelasatende.config.IaConfig;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.dto.QualidadeRascunhoDTO;
import com.freelasatende.service.interfaceServico.IaProvider;
import com.freelasatende.service.interfaceServico.QualidadeRascunhoService;
import com.freelasatende.util.IaSafetyPolicy;
import com.freelasatende.util.RetryUtils;
import com.freelasatende.util.TomLance99;
import com.freelasatende.model.enums.PlataformaFreela;
import lombok.extern.slf4j.Slf4j;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
final class AvaliadorIaPropostaHelper {

    private static final int LIMITE_PROPOSTA = 900;
    private static final Pattern FIM_DE_FRASE = Pattern.compile(
        "(?:(?<!\\b(?:sr|sra|srta|dr|dra|prof|profa|ex))\\.|[!?\u2026])[\"')\u201d]*(?=\\s|$)",
        Pattern.CASE_INSENSITIVE);
    private static final Pattern VALOR_FINAL = Pattern.compile("R\\$\\h*\\d+(?:\\.\\d{3})*(?:[,.]\\d{2})?\\s*$");
    private static final int MAX_TENTATIVAS_PROPOSTA_VALIDA = 3;

    private AvaliadorIaPropostaHelper() {
    }

    static String gerarTextoValido(
        IaProvider iaProvider,
        IaConfig iaConfig,
        IaSafetyPolicy iaSafetyPolicy,
        QualidadeRascunhoService qualidadeRascunhoService,
        Projeto projeto,
        String promptBase
    ) throws Exception {
        boolean lance99 = projeto != null && projeto.getPlataforma() == PlataformaFreela.FREELAS_99;
        boolean reservaEnviavel = false;
        RuntimeException ultimaFalha = null;
        String ultimoTextoSano = null;
        String ultimaPropostaCompleta = null;
        for (int tentativa = 1; tentativa <= MAX_TENTATIVAS_PROPOSTA_VALIDA; tentativa++) {
            String prompt = promptComCorrecao(promptBase, tentativa, ultimaFalha, lance99);
            String resposta = RetryUtils.comRetryChecked(
                // Modelos de raciocinio (glm-5.3-flash, Gemini free) gastam o
                // max_tokens com reasoning e devolvem content vazio; medido em
                // producao em 17/09 com orcamento de 700. O excedente nao e
                // cobrado: a API cobra pelo token realmente usado.
                () -> iaProvider.enviar(prompt, 3000),
                iaConfig.getMaxRetries(),
                "gerar-proposta-" + (projeto != null ? projeto.getId() : "sem-projeto") + "-tentativa-" + tentativa
            );

            try {
                return validar(resposta, iaSafetyPolicy, qualidadeRascunhoService, lance99);
            } catch (RuntimeException e) {
                ultimaFalha = e;
                if (resposta != null && !resposta.isBlank()) {
                    String saneada = iaSafetyPolicy.sanitize(resposta, LIMITE_PROPOSTA);
                    if (saneada != null && !saneada.isBlank()) {
                        String completa = semFraseCortada(saneada);
                        ultimoTextoSano = saneada;
                        if (!completa.isBlank()) {
                            boolean enviavel = lance99
                                && MensagemClienteGuardServiceImpl.motivoReprovacaoLance99(completa) == null
                                && !qualidadeRascunhoService.avaliar(TomLance99.semTermosDoProjeto(completa)).bloqueante();
                            if (!reservaEnviavel || enviavel) {
                                ultimaPropostaCompleta = completa;
                                reservaEnviavel = enviavel;
                            }
                        }
                    }
                }
                if (tentativa < MAX_TENTATIVAS_PROPOSTA_VALIDA) {
                    log.warn(
                        "Texto de proposta invalido na tentativa {}/{}; solicitando nova geracao: {}",
                        tentativa,
                        MAX_TENTATIVAS_PROPOSTA_VALIDA,
                        e.getMessage()
                    );
                }
            }
        }
        // Nao perder o projeto inteiro porque o modelo falhou na redacao: com texto
        // sanizado disponivel, entrega a melhor versao gerada em vez de propagar erro.
        if (ultimoTextoSano != null && !ultimoTextoSano.isBlank()) {
            log.warn("Usando melhor rascunho de proposta apos esgotar tentativas de geracao ideal.");
            return ultimaPropostaCompleta != null ? ultimaPropostaCompleta : ultimoTextoSano;
        }
        throw ultimaFalha != null
            ? ultimaFalha
            : new IllegalStateException("IA nao gerou texto de proposta valido.");
    }

    private static String validar(
        String resposta,
        IaSafetyPolicy iaSafetyPolicy,
        QualidadeRascunhoService qualidadeRascunhoService,
        boolean lance99
    ) {
        if (resposta == null || resposta.isBlank()) {
            throw new IllegalStateException("IA retornou texto de proposta vazio.");
        }

        String saneada = iaSafetyPolicy.sanitize(resposta, LIMITE_PROPOSTA);
        if (saneada == null || saneada.isBlank()) {
            throw new IllegalStateException("IA gerou texto de proposta bloqueado pela politica de seguranca.");
        }
        saneada = semFraseCortada(saneada);
        if (saneada.isBlank()) {
            throw new IllegalStateException("IA gerou texto de proposta sem nenhuma frase completa.");
        }
        if (lance99) {
            String motivo = MensagemClienteGuardServiceImpl.motivoReprovacaoLance99(saneada);
            if (motivo != null) {
                throw new IllegalStateException("IA gerou texto de proposta reprovado pela trava de envio (" + motivo + ").");
            }
        }
        if (AvaliadorIaRuntimeHelper.textoPropostaInvalido(saneada, !lance99)) {
            throw new IllegalStateException("IA gerou texto de proposta reprovado pela qualidade.");
        }
        // Repassa os sinais do juiz para a proxima tentativa saber o que corrigir,
        // em vez de receber apenas "reprovado pela qualidade".
        QualidadeRascunhoDTO qualidade = qualidadeRascunhoService.avaliar(lance99 ? TomLance99.semTermosDoProjeto(saneada) : saneada);
        if (!"APROVAR".equalsIgnoreCase(qualidade.getDecisaoRecomendada())) {
            String sinais = qualidade.getSinais() != null && !qualidade.getSinais().isEmpty()
                ? String.join(", ", qualidade.getSinais())
                : "nao especificado";
            throw new IllegalStateException(
                "IA gerou texto de proposta reprovado pela qualidade (sinais: " + sinais + ")."
            );
        }
        if (AvaliadorIaRuntimeHelper.contemCaracteresCjk(saneada)) {
            throw new IllegalStateException("IA gerou texto de proposta com caracteres de outro idioma (CJK).");
        }
        return saneada;
    }

    /** A IA as vezes para no meio da ultima frase; o cliente recebe so ate a ultima completa. */
    static String semFraseCortada(String texto) {
        if (VALOR_FINAL.matcher(texto).find()) {
            return texto.trim();
        }
        Matcher fim = FIM_DE_FRASE.matcher(texto);
        int corte = 0;
        while (fim.find()) {
            corte = fim.end();
        }
        return texto.substring(0, corte).trim();
    }

    private static String promptComCorrecao(String promptBase, int tentativa, RuntimeException falhaAnterior, boolean lance99) {
        if (tentativa <= 1 || falhaAnterior == null) {
            return promptBase;
        }
        String motivo = falhaAnterior.getMessage() != null ? falhaAnterior.getMessage() : falhaAnterior.getClass().getSimpleName();
        return promptBase + String.format("""

            A tentativa anterior foi descartada pelo sistema: %s

            Gere uma NOVA proposta final real para o cliente agora.
            Obrigatorio:
            - Nao retorne vazio
            - Se o motivo citar "texto_longo" ou "texto_longo_demais", escreva bem mais curto, alvo de 350 caracteres
            - Se o motivo citar "ideia_repetida", diga cada coisa uma unica vez e remova parafrase do que ja foi dito
            - Se o motivo citar "politica de seguranca", retire nome de aplicativo de mensagem ou e-mail, Pix, telefone, link, "por fora", "garantido" e "100%%"; diga "aplicativo de mensagens" ou "pagamento instantaneo"
            - Nao use lista, placeholder, saudacao formal ou texto de template
            - Nao fale de desconto, novo valor, %s ou contato fora da plataforma
            %s- Nao explique a falha
            - Responda somente com o texto que pode ir para o cliente
            """, motivo, lance99 ? "prazo diferente do informado" : "prazo fechado",
            lance99 ? "- Se o motivo citar \"trava de envio\", reescreva sem o termo citado e sem se apresentar como sistema ou mensagem automatica; no maximo 2 perguntas\n" : "");
    }
}
