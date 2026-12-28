# Operacao Local

Este projeto assume operacao local, com controle explicito de modo, escrita real e revisao humana quando o modo exigir.

## Acesso ao painel e a API

Toda rota `/api/**` so responde a dois tipos de pedido; os demais recebem 403:

- pedido feito na propria maquina (`localhost`), sem passar por proxy e sem vir de outro site aberto no navegador;
- pedido com o token de `CONTROLE_API_TOKEN`, no cabecalho `X-Control-Token` (ou `Authorization: Bearer`).

Pelo Docker o navegador nunca conta como a propria maquina, mesmo no mesmo computador. Defina `CONTROLE_API_TOKEN` no deploy; o painel pede o valor uma vez e o guarda naquele navegador. A pagina `/dashboard` abre sem token porque nao carrega dados.

## Modos

- `ENSINAMENTO`: a abordagem inicial curta ainda sai sozinha se `real.write.enabled=true`, e o lance do 99Freelas depois das aprovacoes iniciais tambem; outras propostas, respostas e o resto viram rascunho e ficam pendentes para revisao/ensino. Para nada sair sem voce, deixe `REAL_WRITE_ENABLED=false`.
- `REGULAR`: opera com revisao quando houver duvida. Pode enviar a abordagem inicial curta automaticamente se `real.write.enabled=true`.
- `LIVRE`: modo liberado. Pode enviar a abordagem inicial curta automaticamente se `real.write.enabled=true`.

## Escrita

- `REAL_WRITE_ENABLED=false` e `REAL_WRITE_SIMULATE=false`: nenhum envio real e nenhum envio simulado.
- `REAL_WRITE_ENABLED=false` e `REAL_WRITE_SIMULATE=true`: registra envio simulado, sem chamada real ao cliente.
- `REAL_WRITE_ENABLED=true`: permite escrita real para os fluxos que o modo atual liberar.

## Lance no 99Freelas

Com `LANCE99_ENABLED=true` (padrao), projeto aprovado no 99Freelas recebe lance com preco, prazo e texto proprio, no lugar de "Ja foi atendido?". `LANCE99_ENABLED=false` mais um restart volta a pergunta curta. As outras plataformas nao mudam.

- Valor: media do site menos 10%. Sem media, usa o preco da tabela do tipo (ajuste, site, automacao, sistema, aplicativo). Nunca abaixo do piso, que so muda no codigo (`TipoServico`).
- Ajuste ou correcao usa AJUSTE, mesmo citando site, app ou API. Titulo com mais de um tipo: com media, "site" vence (menos quando cita aplicativo); sem media, vale o de maior piso. Sem tipo reconhecido, usa SITE. Sem media, SITE ou AUTOMACAO com 4 ou mais funcoes de sistema na descricao usa SISTEMA.
- Envio: sai sozinho em qualquer modo, inclusive `ENSINAMENTO`, sem aprovacao no Telegram (decisao do dono, 28/12/2026).
- Pausa: com `LANCE99_RESERVA_CONEXOES` (50) conexoes ou menos, estoque nao lido, ou confirmacao de padrao suspeito nas ultimas 24h, nenhum lance sai e nada e perguntado. A checagem se repete a cada 10 minutos; reserva, padrao suspeito e saldo ilegivel por 3 checagens seguidas geram no maximo um aviso por dia. Lance que falha gera um aviso proprio.
- Ajuste unico: de 1h (`LANCE99_REVISAO_HORAS`) a 72h depois, se a media surgiu, o valor muda uma vez e o Telegram avisa. Nao muda se o cliente ja respondeu ou se voce alterou o lance no site.
- Tabela: toda segunda, 9h, com pelo menos 10 projetos do tipo em 90 dias; muda no maximo 15% por semana e avisa no Telegram.
- Resultado: a pagina publica de cada lance dos ultimos 30 dias e relida a cada 3h ate ter vencedor (`LANCE99_PERFIL` diz qual perfil e o nosso). Projeto ganho avisa na hora; toda segunda, 9h05, sai o resumo.
- Triagem: n8n, Make, Chatwoot e app nativo sao atendidos. Processo judicial, biometria, hardware e robo de trading continuam recusados.

## Aprendizado com as suas mensagens

- Entram como exemplos nas respostas e propostas: textos que voce aprovou ou mandou refazer, mensagens que voce digitou direto no site e a primeira mensagem que o cliente respondeu.
- Orientacao escrita por voce vira regra com as suas palavras. Botao pronto (robotico, longo, repetido) continua usando a frase pronta.
- Mensagem do site anterior ao primeiro registro de envio daquela plataforma nao e aprendida: nao da para saber se foi voce ou o bot. Onde o site nao mostra a data exata (Workana, Freelancer Brasil), so aprende em conversa aberta pelo bot.
- Telefone, e-mail, link, CPF/CNPJ e nome na saudacao sao mascarados antes de gravar ou ir para a IA. Texto que combina contato ou pagamento por fora nao ensina.
- WhatsApp: na conversa, use Exportar conversa > Sem midia e envie o `.txt` ou `.zip` (ate 20 MB) ao bot no Telegram, com o seu nome na legenda, igual aparece na conversa. So as suas mensagens sao usadas, o arquivo nao e guardado e o bot responde com os padroes que tirou. O arquivo passa pelos servidores do Telegram.
- Os padroes do WhatsApp ficam em `data/manual-voz-whatsapp.md`; apagar esse arquivo desfaz o manual. Os exemplos ficam em `aprendizados` com `origem_feedback = 'WHATSAPP'`.

## Abordagem inicial automatica

Fora do 99Freelas com lance ligado, em projetos novos que ainda nao foram processados, quando a IA avaliar que o projeto e atendivel, o sistema usa a abordagem curta:

```text
Ja foi atendido?
```

Essa mensagem so pode ser enviada automaticamente em `REGULAR` ou `LIVRE` com `REAL_WRITE_ENABLED=true`. Antes do envio real, o sistema precisa confirmar:

- limite diario de conexoes disponivel;
- ausencia de uma acao pendente ja aberta para o projeto;
- validacao do rascunho pela guarda de mensagem.

Reputacao baixa ou ausencia de nota do cliente nao bloqueia essa abordagem inicial. A mensagem curta serve para confirmar se ainda existe abertura antes de gastar proposta completa.

A reserva minima `sistema.min-conexoes-reserva` vale para propostas, nao para a abordagem inicial curta. Se o limite diario impedir o envio, a abordagem nao vira pendencia humana: ela aguarda nova disponibilidade para tentativa automatica. Nao e feito envio real nem registro de uso de conexao nesse caso.

### Triagem de capacidade

A avaliacao da abordagem inicial decide se vale abrir conversa, nao se o projeto ja esta pronto para proposta. Projetos de desenvolvimento web compativeis, como site, blog, WordPress, app web ou SaaS, podem receber a pergunta curta mesmo quando ainda precisarem de detalhamento de escopo, SEO/RSS, assinatura ou integracao web usual.

O filtro continua recusando automaticamente demandas com bloqueadores criticos, como app nativo, `n8n`/RD Station, hardware, biometria, automacao juridica/financeira critica ou seguranca sensivel.

### Recuperar projeto ignorado

Quando uma auditoria confirmar que um projeto foi ignorado por uma regra antiga, ele pode ser reavaliado pontualmente sem apagar o historico:

```bash
curl -X POST http://127.0.0.1:18084/api/controle/projetos/ID_DO_PROJETO/reprocessar
```

O endpoint aceita apenas projeto atualmente `IGNORADO`, descarta a avaliacao em cache e usa o modo operacional atual. Em `REGULAR` ou `LIVRE`, uma abordagem aprovada pode ser enviada imediatamente se a escrita real estiver ligada; em `ENSINAMENTO`, ela fica pendente. O guardiao antirrepeticao e o limite diario de conexoes continuam valendo.

## Operacao segura

Use `scripts/start-safe.sh` para subir com escrita real desligada, Telegram simulado, scheduler desligado e perfil `local-h2`.

O status deve ser conferido por:

```bash
scripts/status-safe.sh
```

Se o processo tiver sido iniciado com `PORT` ou `SESSION_NAME` customizados, o script usa `target/runtime/freelas-safe.pid` e `target/runtime/freelas-safe.env` para encontrar a porta e a sessao corretas.

## Prioridades de manutencao

1. Manter scripts locais previsiveis: `tmux` por nome exato, porta real detectada e parada limpa.
2. Deixar dashboard e docs sempre alinhados com a regra de modo/escrita.
3. Reduzir classes grandes aos poucos, com extracoes pequenas e testadas antes de mover fluxo critico.
