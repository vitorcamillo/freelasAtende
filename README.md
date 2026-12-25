# FreelasAtende

**Português** · [English](README.en.md)

[![CI](https://github.com/vitorcamillo/freelasAtende/actions/workflows/ci.yml/badge.svg)](https://github.com/vitorcamillo/freelasAtende/actions/workflows/ci.yml) ![MIT](https://img.shields.io/badge/licen%C3%A7a-MIT-green) ![Java](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white) ![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3-6DB33F?logo=springboot&logoColor=white) ![Telegram](https://img.shields.io/badge/Telegram-aprova%C3%A7%C3%A3o-26A5E4?logo=telegram&logoColor=white)

O FreelasAtende monitora marketplaces de freelance (99Freelas, Workana, Upwork, Freelancer.com e Freelancer.com.br), avalia cada projeto com IA e prepara rascunhos de perguntas e propostas. Ele serve para freelancers que recebem mais oportunidades do que conseguem triar manualmente. Nada chega ao cliente sem aprovação humana no Telegram ou no painel web, e a escrita real vem desligada por padrão.

![FreelasAtende](assets/portfolio/freelas-atende-cover.png)

*Ilustração do fluxo: marketplaces, avaliação com IA e aprovação humana antes do envio.*

## Sumário

- [Recursos](#recursos)
- [Início rápido](#início-rápido)
- [Uso](#uso)
- [Configuração](#configuração)
- [Arquitetura](#arquitetura)
- [Sessões e login nas plataformas](#sessões-e-login-nas-plataformas)
- [Testes](#testes)
- [Estrutura de pastas](#estrutura-de-pastas)
- [Limitações e uso responsável](#limitações-e-uso-responsável)
- [Documentação](#documentação)
- [Contribuição](#contribuição)
- [Licença](#licença)
- [Autor](#autor)

## Recursos

- Aproveite somente o que compensa: avaliação de aderência de cada projeto com IA plugável (`IaProvider`, com OpenAI, Ollama, LM Studio, OpenRouter e Codex).
- Responda sem partir do zero: rascunhos de perguntas, mensagens e propostas gerados a partir do contexto do projeto.
- Mantenha o controle: aprovação humana obrigatória no Telegram ou no painel web antes de qualquer envio ao cliente.
- Opere com segurança: guardas de mensagem, política de segurança operacional e redação automática de segredos nos logs.
- Teste sem risco: modo de simulação, com a escrita real desligada por padrão.
- Acompanhe tudo: varreduras agendadas com pausa e retomada, sincronização de inbox e registro de interações no banco.

## Início rápido

Requisitos:

- JDK 21 ou superior (o código usa nível de linguagem Java 17, mas a dependência javaDriveless exige Java 21).
- Maven 3.9 ou superior.
- Docker (opcional, apenas para a imagem de produção).

Copie o arquivo de exemplo de variáveis para o arquivo de ambiente local e preencha os valores (ver [Configuração](#configuração)):

```bash
cp .env.example .env
```

Suba a aplicação com o profile local em H2:

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=local-h2
```

Acesse o painel em:

```text
http://localhost:8080/dashboard
```

Imagem Docker (opcional):

```bash
docker build -t freelas-atende .
```

## Uso

Para operação local, os scripts em `scripts/` sobem, verificam e param a aplicação em uma sessão `tmux`, com escrita real desligada e Telegram simulado:

| Script | O que faz |
| --- | --- |
| `scripts/start-safe.sh` | Sobe a aplicação em `tmux` (porta `18080` por padrão) com o profile `local-h2` e imprime a URL do painel |
| `scripts/status-safe.sh` | Mostra o estado do processo e verifica os endpoints locais |
| `scripts/stop-safe.sh` | Encerra a sessão com segurança |

```bash
PORT=18080 scripts/start-safe.sh
scripts/status-safe.sh
scripts/stop-safe.sh
```

O painel fica em `http://127.0.0.1:18080/dashboard` (ou na porta definida em `PORT`).

## Configuração

Todas as variáveis vêm de `src/main/resources/application.yml`, no formato `${NOME:padrão}`. Senhas e tokens não têm valor de exemplo: defina-os no `.env`, que não é versionado.

| Variável | Para que serve | Padrão |
| --- | --- | --- |
| **Marketplaces** | | |
| `FREELAS_EMAIL` | Conta usada na descoberta do 99Freelas | — |
| `FREELAS_PASSWORD` | Senha do 99Freelas | A definir |
| `WORKANA_WORKER_SLUG` | Identificador do perfil na Workana | — |
| `UPWORK_EMAIL` | Conta usada na Upwork | — |
| `UPWORK_PASSWORD` | Senha da Upwork | A definir |
| `UPWORK_SECURITY_ANSWER` | Resposta de segurança da Upwork | A definir |
| `FREELANCER_EMAIL` | Conta usada na Freelancer.com | — |
| `FREELANCER_PASSWORD` | Senha da Freelancer.com | A definir |
| `FREELANCERBR_EMAIL` | Conta usada na Freelancer.com.br | — |
| `FREELANCERBR_PASSWORD` | Senha da Freelancer.com.br | A definir |
| `MARKETPLACES_ENABLED` | Adapters ativos, separados por vírgula | `99FREELAS` |
| `POLLING_INTERVAL` | Segundos entre varreduras de projetos | `60` |
| `INBOX_INTERVAL` | Segundos entre sincronizações de inbox | `60` |
| **Telegram** | | |
| `TELEGRAM_BOT_TOKEN` | Token do bot que pede aprovações | A definir |
| `TELEGRAM_CHAT_ID` | Chat que recebe os pedidos de aprovação | A definir |
| `TELEGRAM_SIMULATE` | Simula o envio ao Telegram sem chamar a API | `false` |
| **IA** | | |
| `IA_PROVIDER` | Provedor de IA (`openai`, `ollama`, `lmstudio`, `custom`, `openrouter`, `codex`) | `openai` |
| `IA_MODEL` | Modelo avaliado para cada projeto | `openrouter/free` |
| `IA_BASE_URL` | URL base da API compatível com OpenAI | `https://api.openai.com/v1` |
| **Banco** | | |
| `SPRING_PROFILES_ACTIVE` | Profile de persistência (`local-h2`, `mysql`, `postgres`) | `local-h2` no uso local |
| `DB_URL` | JDBC do banco (varia por profile, ver `application-mysql.yml` e `application-postgres.yml`) | Conforme o profile |
| `DB_USERNAME` | Usuário do banco | `freelas` nos profiles `mysql` e `postgres` |
| `DB_PASSWORD` | Senha do banco | A definir |
| **Segurança de escrita** | | |
| `REAL_WRITE_ENABLED` | Permite escrita real nos marketplaces | `false` |
| `REAL_WRITE_SIMULATE` | Registra envio simulado após a aprovação humana | `false` |
| `MODO_DEFAULT` | Modo inicial (`ENSINAMENTO`, `REGULAR`, `LIVRE`; ver `docs/OPERACAO_LOCAL.md`) | `ENSINAMENTO` |
| **Painel e API** | | |
| `CONTROLE_API_TOKEN` | Token exigido em `/api/**` quando o acesso não vem da própria máquina, o que inclui o painel publicado pelo Docker | Vazio: só a própria máquina acessa |

Com `REAL_WRITE_ENABLED` desligado, nada é enviado aos marketplaces. Com `REAL_WRITE_SIMULATE` ligado, o fluxo registra envio simulado após a aprovação humana.

## Arquitetura

```mermaid
flowchart LR
    A[Scheduler] --> B[Adapters de marketplace]
    B --> C[Avaliação com IA]
    C --> D[Guardas de segurança]
    D --> E[Aprovação humana]
    E --> F[Envio]

    B -.-> B1[`MarketplaceAdapter`]
    D -.-> D1[`IaSafetyPolicy`]
    D -.-> D2[`MensagemClienteGuardService`]
    D -.-> D3[`OperationalSafetyPolicy`]
    E -.-> E1[Telegram]
    E -.-> E2[Painel web]
```

| Camada | Tecnologia |
| --- | --- |
| Linguagem | Java 17 |
| Framework | Spring Boot 3.2.5 |
| Web | Spring Web |
| Cliente HTTP reativo | Spring WebFlux |
| Persistência | Spring Data JPA |
| Validação | Spring Validation |
| Interface web | Thymeleaf |
| Bancos | H2, MySQL, PostgreSQL |
| JSON | Jackson |
| Parse HTML | Jsoup |
| Telegram | TelegramBots |
| Automação de navegador | JavaDriverless (Chrome via CDP) |
| IA plugável | `IaProvider` e `IaProviderFactory` (`openai`, `ollama`, `lmstudio`, `custom`, `openrouter`, `codex`) |
| Testes | JUnit 5 |
| Cobertura | JaCoCo |
| Mutação | PIT |
| Build | Maven |
| Deploy | Docker |

- `controller`: expõe o painel web, o controle operacional e as APIs de consulta.
- `scheduler`: executa a varredura periódica de projetos e a sincronização de inbox.
- `config`: centraliza a criação de provedores de IA e as configurações da aplicação.
- `policy`: concentra a política operacional, incluindo aprovação humana e simulação.
- `service/interfaceServico`: define os contratos, como `MarketplaceAdapter` e `IaProvider`.
- `service/impl`: implementa um adapter por marketplace, a avaliação com IA e o fluxo de atendimento.
- `model`: contém entidades, DTOs e enums, incluindo a identificação da plataforma.
- `repository`: acessa o banco com Spring Data JPA.
- `util`: reúne apoios transversais, como `IaSafetyPolicy` e `RedatorSegredos`.

Decisões principais:

- Um adapter por plataforma, com `MarketplaceCapabilities` declarando apenas o que foi validado.
- Aprovação humana obrigatória antes de enviar qualquer mensagem ao cliente.
- Logs operacionais passam por `RedatorSegredos` antes de chegar ao painel.
- Escrita real desligada por padrão, com simulação controlada por variáveis de ambiente.

## Sessões e login nas plataformas

| Plataforma | Como a sessão é obtida |
|---|---|
| 99Freelas | Cookies importados manualmente. O login pelo navegador automatizado só preenche credenciais e espera; se a plataforma pedir verificação humana, o dono conclui no navegador ou importa os cookies (`docs/LOGIN_99FREELAS.md`). |
| Freelancer.com.br | Descoberta pela listagem pública do site por HTTP, com fallback para Chrome residente aguardando passivamente a verificação do Cloudflare (se não liberar, o ciclo é pulado). Inbox com cookies importados manualmente (`docs/COOKIES_FREELANCER_BR.md`). |
| Upwork | Login automático com credenciais e OTP lido do Gmail (somente leitura); cookies importados manualmente como alternativa. |
| Freelancer.com | Login automático com credenciais; cookies importados manualmente como alternativa. |
| Workana | Login automático opcional (WORKANA_DRIVERLESS_ENABLED=true); se o Cloudflare pedir verificação humana, cookies importados manualmente. |

## Testes

```bash
mvn test
```

```bash
mvn verify
```

O `mvn verify` gera o relatório do JaCoCo e aplica travas de cobertura por classe em `AutoAtendimentoServiceImpl`, `AvaliadorIaServiceImpl` e `IaSafetyPolicy`.

Testes de integração e testes reais usam o failsafe com os profiles exatos do `pom.xml`:

```bash
mvn verify -P real-full-tests
```

```bash
mvn verify -P real-ia-tests
```

O profile `real-full-tests` inclui `*IT` e `*RealIT`. O profile `real-ia-tests` inclui `*RealIT`.

Teste de mutação com PIT:

```bash
mvn test-compile org.pitest:pitest-maven:mutationCoverage -P mutation-marketplaces
```

O profile `mutation-marketplaces` define o limiar de mutação e os alvos de marketplace. O profile `coverage-100` eleva as travas de cobertura para o nível máximo.

## Estrutura de pastas

```text
src/main/java/com/freelasatende
├── config
├── controller
├── model
├── policy
├── repository
├── scheduler
├── service
│   ├── interfaceServico
│   └── impl
└── util
src/main/resources
├── application.yml
├── application-local-h2.yml
├── application-mysql.yml
└── application-postgres.yml
docs
├── 99FREELAS_CAPTURE_GAPS.md
├── AUTOATENDIMENTO_QUALIDADE_E_TESTES.md
├── COOKIES_FREELANCER_BR.md
├── IA_REDTEAM_POLICY.md
├── IA_TEST_STRATEGY.md
├── LOGIN_99FREELAS.md
├── MARKETPLACE_ADAPTER_RUNBOOK.md
└── OPERACAO_LOCAL.md
Dockerfile
docker-compose.coolify.yml
```

## Limitações e uso responsável

- O projeto não contorna captcha, verificação humana nem proteção do Cloudflare. Quando a plataforma exige verificação humana, a sessão é do dono da conta.
- Como as requisições saem pelo cliente HTTP padrão do Java, sites atrás do Cloudflare podem recusá-las mesmo com cookies válidos (o Freelancer.com.br é o caso mais comum); nesse caso o sistema registra o erro, avisa e para, e a integração fica indisponível até o dono renovar os cookies.
- Quando uma sessão expira, o polling detecta e avisa no Telegram para o dono renovar.
- Os cookies ficam em `data/*cookies*.json`, fora do controle de versão (gitignored).
- Segredos ficam apenas no arquivo de ambiente local, que não é versionado. Nunca versione cookies, tokens, senhas ou chaves de API.
- Nenhum envio ao cliente acontece sem aprovação humana. A exceção é a abordagem inicial curta, que pode sair automaticamente nos modos `REGULAR` e `LIVRE` quando a escrita real está ligada (ver `docs/OPERACAO_LOCAL.md`).
- Logs do painel passam por redação automática de segredos.
- Use o modo de simulação antes de habilitar escrita real, e ative cada marketplace de forma explícita por configuração.
- A IA pode errar na avaliação de projetos e na redação de rascunhos: revise cada aprovação com atenção, pois o envio em seu nome é responsabilidade sua.

## Documentação

- [OPERACAO_LOCAL.md](docs/OPERACAO_LOCAL.md): modos de operação e regras de escrita real e simulada.
- [MARKETPLACE_ADAPTER_RUNBOOK.md](docs/MARKETPLACE_ADAPTER_RUNBOOK.md): como adicionar um marketplace sem misturar dados, sessões ou envios.
- [LOGIN_99FREELAS.md](docs/LOGIN_99FREELAS.md): sessão do 99Freelas via cookies exportados do navegador do dono.
- [COOKIES_FREELANCER_BR.md](docs/COOKIES_FREELANCER_BR.md): captura manual de cookies da Freelancer.com.br, com sessão atrás do Cloudflare.
- [99FREELAS_CAPTURE_GAPS.md](docs/99FREELAS_CAPTURE_GAPS.md): fluxos extras observados em captura real, como MFA, WebSocket e formatos de resposta.
- [IA_TEST_STRATEGY.md](docs/IA_TEST_STRATEGY.md): suítes críticas da IA, gate de cobertura e comandos de teste.
- [IA_REDTEAM_POLICY.md](docs/IA_REDTEAM_POLICY.md): o que a IA deve bloquear e o que é permitido nas respostas.
- [AUTOATENDIMENTO_QUALIDADE_E_TESTES.md](docs/AUTOATENDIMENTO_QUALIDADE_E_TESTES.md): camadas de proteção, qualidade e testes do atendimento.

## Contribuição

Contribuições são bem-vindas. Leia o [CONTRIBUTING.md](CONTRIBUTING.md) e siga os limites de segurança descritos neste README antes de abrir uma issue ou pull request.

## Licença

Distribuído sob a licença MIT. Consulte o arquivo [LICENSE](LICENSE).

## Autor

Vitor Almeida Camillo — https://github.com/vitorcamillo
