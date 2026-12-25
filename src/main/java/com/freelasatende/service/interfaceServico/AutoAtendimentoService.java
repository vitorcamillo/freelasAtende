package com.freelasatende.service.interfaceServico;

import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.model.enums.PlataformaFreela;

import java.util.Collection;
import java.util.List;

public interface AutoAtendimentoService {

    void processarProjeto(Projeto projeto, ModoSistema modo);

    String reprocessarProjetoIgnorado(Long projetoId, ModoSistema modo);

    /** Projetos cujo primeiro contato nao saiu por sessao expirada ou rede fora do ar, para nova tentativa. */
    List<Projeto> abordagensAdiadas(PlataformaFreela plataforma);

    void sincronizarInbox(ModoSistema modo);

    void sincronizarInbox(ModoSistema modo, int limiteConversas);

    void sincronizarInbox(ModoSistema modo, int limiteConversas, Collection<PlataformaFreela> plataformas);

    String processarFeedback(Long acaoId, boolean aprovado, String comentario);

    String reescreverAcao(Long acaoId, String novoTexto, String comentario);

    String registrarContextoEnsino(Long acaoId, String orientacaoUsuario);

    String responderDuvidaIa(Long acaoId, String respostaUsuario, String regraConfirmada);

    long contarAcoesPendentes();

    void otimizarMemoriaContexto();

    void cancelarPropostasAntigas(int dias);
}
