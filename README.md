# CaseLine AI

A voice AI assistant for fraud investigation, evidence-based case explanations, and controlled escalation.

**Status: foundation with provider setup checks.** This repository contains a Java 21 / Spring Boot
REST API, health probes, automated tests, container configuration, and a private command-line
preflight for Twilio and AI configuration. The optional remote preflight checks account/number and
model metadata access. It does **not** yet make telephone calls, generate AI responses, store fraud
cases, or provide a React interface. It is not ready for hackathon submission or production use.

## Run Locally

Prerequisites: JDK 21 or later, with `JAVA_HOME` pointing to that JDK. Maven is downloaded by the
included wrapper on first use; a separate Maven installation is not required.

On macOS with JDK 21 installed:

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
./mvnw --batch-mode --no-transfer-progress clean verify
java -jar backend/target/caseline-api.jar
```

The API binds to loopback by default:

- Status: http://127.0.0.1:8280/api/v1/system/status
- Health: http://127.0.0.1:8280/actuator/health
- Liveness: http://127.0.0.1:8280/actuator/health/liveness
- Readiness: http://127.0.0.1:8280/actuator/health/readiness

Expected status response:

```json
{"application":"caseline-ai","stage":"FOUNDATION","liveVoiceAvailable":false}
```

An `UP` health response means the Java application is running, not that voice or AI integrations work.
There is no web UI or Swagger UI in this first increment.
To use a different port: `SERVER_PORT=8281 java -jar backend/target/caseline-api.jar`.

## Provider Setup

Follow [provider setup](docs/PROVIDER_SETUP.md) for accounts, secrets and the remaining manual checks.
The application reads an optional `.env` in its working directory, or process environment variables.
Use the unquoted `KEY=value` format in `.env.example`; do not put secrets in commands, commits or chat.
No credentials are needed to build, run tests or start the foundation API.

After building, check configuration without making network requests:

```bash
java -jar backend/target/caseline-api.jar --preflight
```

Explicitly check provider access using read-only requests:

```bash
java -jar backend/target/caseline-api.jar --preflight --check-providers
```

These commands exit instead of starting an HTTP server. Reports contain check names and safe messages,
not credentials, account identifiers, phone numbers or raw provider responses. Missing configuration
returns exit code 1; no provider requests are sent until all configuration checks pass. Preflight
success never means that ConversationRelay, AI generation, public HTTPS/WSS or a real call works.

## Docker

With Docker Engine running:

```bash
docker compose up --build -d
curl --fail http://127.0.0.1:8280/actuator/health
docker compose down
```

The container runs as a non-root user and is published on localhost only. To change the host port,
set `CASELINE_HTTP_PORT` in your shell or a local `.env` file (see `.env.example`).
The Dockerfile runs the same Maven test suite during its build.
Compose passes the selected provider settings as environment variables; `.env` is not copied into
the image. Do not publish `docker compose config` output or container inspection output after adding
secrets, because those tools can display environment values.

```bash
docker compose run --rm --no-deps api --preflight
```

Add `--check-providers` only when you intend to send the read-only checks. The normal container startup
does not contact providers. A running Docker Engine is needed to test the container path.

## Planned Experience

An authorised investigator will be able to call the agent, retrieve a case, ask why it was flagged,
request exact statistics, and confirm an escalation. The assistant will not independently declare
fraud or authorise financial transactions.

Planned stack:

- Twilio Programmable Voice and ConversationRelay for telephone and speech interaction.
- A pretrained language model, provider to be selected, for conversation and constrained tool calls.
- Java 21 / Spring Boot for authenticated tools and application logic.
- PostgreSQL for fictional cases, notes and audit records.
- React / TypeScript for the operator console.
- Docker and HTTPS/WSS deployment on a server.

No model training or fraud-research dataset is required for this voice MVP.

## Structure

```text
backend/
  src/main/java/ai/caseline/
    cli/           Private command-line setup checks
    config/        Provider settings and HTTP client configuration
    controllers/   HTTP endpoints
    dto/           Request and response contracts
    enums/         Shared application enums
    services/      Application behaviour
  src/main/resources/application.yml
  src/test/java/ai/caseline/
docs/              Implementation and submission roadmap
pom.xml            Maven reactor, Java and Spring Boot versions
compose.yml        Local container entry point
```

Add `entities` and `repositories` packages when their functionality is implemented.
Keep persistence entities out of API responses and controllers thin. A future `web/` directory will
hold the console; it is not implemented yet.

## Project Boundaries

CaseLine AI is a new, independently runnable project. No code, data, models, credentials, or documents
have been copied from OEFMS. That private platform is not a build or runtime dependency.
Any future integration must use authenticated APIs and remain optional; the public demo must work
with fictional cases without access to private infrastructure.

Never commit `.env` files, Twilio/LLM credentials, call recordings, transcripts, real customer records,
or downloaded fraud datasets. The only current endpoints expose application status and health;
case access and write operations must not be added without appropriate authentication and authorisation.

See [the roadmap](docs/ROADMAP.md) for milestones and acceptance checks.

## Licence

[Apache License 2.0](LICENSE). Third-party services and any future datasets have their own terms.
