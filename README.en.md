# FreelasAtende

[Português](README.md) · **English**

[![CI](https://github.com/vitorcamillo/freelasAtende/actions/workflows/ci.yml/badge.svg)](https://github.com/vitorcamillo/freelasAtende/actions/workflows/ci.yml) ![MIT](https://img.shields.io/badge/license-MIT-green) ![Java](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white) ![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3-6DB33F?logo=springboot&logoColor=white) ![Telegram](https://img.shields.io/badge/Telegram-approval-26A5E4?logo=telegram&logoColor=white)

FreelasAtende monitors freelance marketplaces (99Freelas, Workana, Upwork, Freelancer.com and Freelancer.com.br), scores each project with AI and prepares drafts of questions and proposals. It is for freelancers who receive more opportunities than they can triage by hand. Nothing reaches the client without human approval on Telegram or the web panel, and real writes ship disabled by default.

![FreelasAtende](assets/portfolio/freelas-atende-cover.png)

*Flow illustration: marketplaces, AI scoring and human approval before sending.*

## Contents

- [Features](#features)
- [Quickstart](#quickstart)
- [Usage](#usage)
- [Configuration](#configuration)
- [Architecture](#architecture)
- [Sessions and platform logins](#sessions-and-platform-logins)
- [Tests](#tests)
- [Folder structure](#folder-structure)
- [Limitations and responsible use](#limitations-and-responsible-use)
- [Documentation](#documentation)
- [Contributing](#contributing)
- [License](#license)
- [Author](#author)

## Features

- Pursue only what pays off: fit scoring of each project with pluggable AI (`IaProvider`, with OpenAI, Ollama, LM Studio, OpenRouter and Codex).
- Never start from a blank page: drafts of questions, messages and proposals generated from the project context.
- Stay in control: mandatory human approval on Telegram or the web panel before anything is sent to the client.
- Operate safely: message guards, operational safety policy and automatic secret redaction in logs.
- Test without risk: simulation mode, with real writes disabled by default.
- Track everything: scheduled scans with pause and resume, inbox sync and interaction history in the database.

## Quickstart

Requirements:

- JDK 21 or newer (the code targets Java 17 language level, but the javaDriveless dependency requires Java 21).
- Maven 3.9 or newer.
- Docker (optional, for the production image only).

Copy the sample variables file to the local environment file and fill in the values (see [Configuration](#configuration)):

```bash
cp .env.example .env
```

Start the application with the local H2 profile:

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=local-h2
```

Open the panel at:

```text
http://localhost:8080/dashboard
```

Docker image (optional):

```bash
docker build -t freelas-atende .
```

## Usage

For local operation, the scripts in `scripts/` start, check and stop the application in a `tmux` session, with real writes disabled and Telegram simulated:

| Script | What it does |
| --- | --- |
| `scripts/start-safe.sh` | Starts the application in `tmux` (port `18080` by default) with the `local-h2` profile and prints the panel URL |
| `scripts/status-safe.sh` | Shows the process state and checks the local endpoints |
| `scripts/stop-safe.sh` | Stops the session safely |

```bash
PORT=18080 scripts/start-safe.sh
scripts/status-safe.sh
scripts/stop-safe.sh
```

The panel is at `http://127.0.0.1:18080/dashboard` (or the port set in `PORT`).

## Configuration

All variables come from `src/main/resources/application.yml`, in the `${NAME:default}` format. Passwords and tokens have no sample value: set them in `.env`, which is not versioned.

| Variable | What it is for | Default |
| --- | --- | --- |
| **Marketplaces** | | |
| `FREELAS_EMAIL` | Account used for 99Freelas discovery | — |
| `FREELAS_PASSWORD` | 99Freelas password | To be set |
| `WORKANA_WORKER_SLUG` | Profile identifier on Workana | — |
| `UPWORK_EMAIL` | Account used on Upwork | — |
| `UPWORK_PASSWORD` | Upwork password | To be set |
| `UPWORK_SECURITY_ANSWER` | Upwork security answer | To be set |
| `FREELANCER_EMAIL` | Account used on Freelancer.com | — |
| `FREELANCER_PASSWORD` | Freelancer.com password | To be set |
| `FREELANCERBR_EMAIL` | Account used on Freelancer.com.br | — |
| `FREELANCERBR_PASSWORD` | Freelancer.com.br password | To be set |
| `MARKETPLACES_ENABLED` | Active adapters, comma-separated | `99FREELAS` |
| `POLLING_INTERVAL` | Seconds between project scans | `60` |
| `INBOX_INTERVAL` | Seconds between inbox syncs | `60` |
| **Telegram** | | |
| `TELEGRAM_BOT_TOKEN` | Token of the bot that requests approvals | To be set |
| `TELEGRAM_CHAT_ID` | Chat that receives approval requests | To be set |
| `TELEGRAM_SIMULATE` | Simulates Telegram delivery without calling the API | `false` |
| **AI** | | |
| `IA_PROVIDER` | AI provider (`openai`, `ollama`, `lmstudio`, `custom`, `openrouter`, `codex`) | `openai` |
| `IA_MODEL` | Model used to score each project | `openrouter/free` |
| `IA_BASE_URL` | Base URL of the OpenAI-compatible API | `https://api.openai.com/v1` |
| **Database** | | |
| `SPRING_PROFILES_ACTIVE` | Persistence profile (`local-h2`, `mysql`, `postgres`) | `local-h2` for local use |
| `DB_URL` | Database JDBC URL (varies by profile, see `application-mysql.yml` and `application-postgres.yml`) | Per profile |
| `DB_USERNAME` | Database user | `freelas` in the `mysql` and `postgres` profiles |
| `DB_PASSWORD` | Database password | To be set |
| **Write safety** | | |
| `REAL_WRITE_ENABLED` | Allows real writes to marketplaces | `false` |
| `REAL_WRITE_SIMULATE` | Records a simulated send after human approval | `false` |
| `MODO_DEFAULT` | Initial mode (`ENSINAMENTO`, `REGULAR`, `LIVRE`; see `docs/OPERACAO_LOCAL.md`) | `ENSINAMENTO` |

With `REAL_WRITE_ENABLED` off, nothing is sent to the marketplaces. With `REAL_WRITE_SIMULATE` on, the flow records a simulated send after human approval.

## Architecture

```mermaid
flowchart LR
    A[Scheduler] --> B[Marketplace adapters]
    B --> C[AI scoring]
    C --> D[Safety guards]
    D --> E[Human approval]
    E --> F[Sending]

    B -.-> B1[`MarketplaceAdapter`]
    D -.-> D1[`IaSafetyPolicy`]
    D -.-> D2[`MensagemClienteGuardService`]
    D -.-> D3[`OperationalSafetyPolicy`]
    E -.-> E1[Telegram]
    E -.-> E2[Web panel]
```

| Layer | Technology |
| --- | --- |
| Language | Java 17 |
| Framework | Spring Boot 3.2.5 |
| Web | Spring Web |
| Reactive HTTP client | Spring WebFlux |
| Persistence | Spring Data JPA |
| Validation | Spring Validation |
| Web UI | Thymeleaf |
| Databases | H2, MySQL, PostgreSQL |
| JSON | Jackson |
| HTML parsing | Jsoup |
| Telegram | TelegramBots |
| Browser automation | JavaDriverless (Chrome via CDP) |
| Pluggable AI | `IaProvider` and `IaProviderFactory` (`openai`, `ollama`, `lmstudio`, `custom`, `openrouter`, `codex`) |
| Tests | JUnit 5 |
| Coverage | JaCoCo |
| Mutation | PIT |
| Build | Maven |
| Deploy | Docker |

- `controller`: exposes the web panel, operational control and query APIs.
- `scheduler`: runs the periodic project scan and inbox sync.
- `config`: centralizes AI provider creation and application settings.
- `policy`: holds the operational policy, including human approval and simulation.
- `service/interfaceServico`: defines the contracts, such as `MarketplaceAdapter` and `IaProvider`.
- `service/impl`: implements one adapter per marketplace, AI scoring and the service flow.
- `model`: holds entities, DTOs and enums, including platform identification.
- `repository`: accesses the database with Spring Data JPA.
- `util`: gathers cross-cutting helpers, such as `IaSafetyPolicy` and `RedatorSegredos`.

Key decisions:

- One adapter per platform, with `MarketplaceCapabilities` declaring only what was validated.
- Mandatory human approval before sending any message to the client.
- Operational logs pass through `RedatorSegredos` before reaching the panel.
- Real writes disabled by default, with simulation controlled by environment variables.

## Sessions and platform logins

| Platform | How the session is obtained |
|---|---|
| 99Freelas | Manually imported cookies. Automated-browser login only fills in credentials and waits; if the platform asks for human verification, the owner completes it in the browser or imports the cookies (`docs/LOGIN_99FREELAS.md`). |
| Freelancer.com.br | Discovery via the site's public listing over HTTP, with fallback to a resident Chrome passively waiting on the Cloudflare check (if it does not clear, the cycle is skipped). Inbox with manually imported cookies (`docs/COOKIES_FREELANCER_BR.md`). |
| Upwork | Automatic login with credentials and OTP read from Gmail (read-only); manually imported cookies as an alternative. |
| Freelancer.com | Automatic login with credentials; manually imported cookies as an alternative. |
| Workana | Manually imported cookies. |

## Tests

```bash
mvn test
```

```bash
mvn verify
```

`mvn verify` generates the JaCoCo report and enforces per-class coverage gates on `AutoAtendimentoServiceImpl`, `AvaliadorIaServiceImpl` and `IaSafetyPolicy`.

Integration and real tests use failsafe with the exact profiles from `pom.xml`:

```bash
mvn verify -P real-full-tests
```

```bash
mvn verify -P real-ia-tests
```

The `real-full-tests` profile includes `*IT` and `*RealIT`. The `real-ia-tests` profile includes `*RealIT`.

PIT mutation testing:

```bash
mvn test-compile org.pitest:pitest-maven:mutationCoverage -P mutation-marketplaces
```

The `mutation-marketplaces` profile sets the mutation threshold and marketplace targets. The `coverage-100` profile raises the coverage gates to the maximum level.

## Folder structure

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

## Limitations and responsible use

- The project does not bypass captchas, human verification or Cloudflare protection. When the platform requires human verification, the session belongs to the account owner.
- Because requests go out through the default Java HTTP client, sites behind Cloudflare may refuse them even with valid cookies (Freelancer.com.br is the most common case); in that case the system logs the error, notifies and stops, and the integration stays unavailable until the owner renews the cookies.
- When a session expires, polling detects it and notifies on Telegram so the owner renews it.
- Cookies live in `data/*cookies*.json`, outside version control (gitignored).
- Secrets stay only in the local environment file, which is not versioned. Never version cookies, tokens, passwords or API keys.
- No message reaches the client without human approval. The exception is the short initial outreach, which may go out automatically in `REGULAR` and `LIVRE` modes when real writes are on (see `docs/OPERACAO_LOCAL.md`).
- Panel logs pass through automatic secret redaction.
- Use simulation mode before enabling real writes, and enable each marketplace explicitly by configuration.
- AI scoring and draft wording can be wrong: review each approval carefully, since sending under your name is your responsibility.

## Documentation

- [OPERACAO_LOCAL.md](docs/OPERACAO_LOCAL.md): operation modes and real vs. simulated write rules.
- [MARKETPLACE_ADAPTER_RUNBOOK.md](docs/MARKETPLACE_ADAPTER_RUNBOOK.md): how to add a marketplace without mixing data, sessions or sends.
- [LOGIN_99FREELAS.md](docs/LOGIN_99FREELAS.md): 99Freelas session via cookies exported from the owner's browser.
- [COOKIES_FREELANCER_BR.md](docs/COOKIES_FREELANCER_BR.md): manual cookie capture for Freelancer.com.br, with the session behind Cloudflare.
- [99FREELAS_CAPTURE_GAPS.md](docs/99FREELAS_CAPTURE_GAPS.md): extra flows seen in a real capture, such as MFA, WebSocket and response formats.
- [IA_TEST_STRATEGY.md](docs/IA_TEST_STRATEGY.md): critical AI suites, coverage gate and test commands.
- [IA_REDTEAM_POLICY.md](docs/IA_REDTEAM_POLICY.md): what the AI must block and what is allowed in replies.
- [AUTOATENDIMENTO_QUALIDADE_E_TESTES.md](docs/AUTOATENDIMENTO_QUALIDADE_E_TESTES.md): service quality, protection layers and tests.

## Contributing

Contributions are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) and follow the safety limits described in this README before opening an issue or pull request.

## License

Distributed under the MIT license. See the [LICENSE](LICENSE) file.

## Author

Vitor Almeida Camillo — https://github.com/vitorcamillo
