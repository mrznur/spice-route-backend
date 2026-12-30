# SpiceRoute Backend

Backend API for **SpiceRoute**, a multi-tenant restaurant operations and feedback platform built with Java, Spring Boot, and PostgreSQL. It provides the application APIs, tenant-aware access control, operational workflows, analytics, and **AI-assisted feedback analysis**.

**Development approach:** SpiceRoute is an **AI-assisted development project**. AI tools are used as aids for software development tasks such as exploring solutions, code review, debugging, and documentation. AI assistance complements—not replaces—engineering judgment, implementation ownership, testing, and verification.

## Technology Stack

- Java 21 and Spring Boot 3.5
- Maven
- Spring Security and JWT authentication with refresh-token rotation
- Spring Data JPA / Hibernate
- PostgreSQL 16 and Flyway
- Configurable Gemini and NVIDIA providers for AI-assisted feedback analysis and summaries
- Springdoc OpenAPI
- ZXing and OpenPDF for QR code generation and PDF exports

## AI-assisted feedback analysis

The AI summary workflow helps restaurant teams interpret customer feedback; it does not make operational decisions on their behalf.

- Owners and managers can request a summary for a branch they are authorized to access.
- A requested date range cannot exceed one year, and at least five usable feedback comments are required.
- Feedback is sampled within a configured input budget. Detected personally identifiable information is stripped before the comments are sent to the AI provider.
- Gemini and NVIDIA are supported through the configured `AI_PROVIDER` setting.
- Generated summaries are stored and can be reused when the feedback input has not changed. Usage is subject to subscription limits.
- AI-generated insights should be reviewed alongside the underlying customer feedback and business context.

## Prerequisites

- JDK 21
- Maven
- Docker Desktop with Docker Compose
- Git

Verify Java and Maven:

```bash
java -version
mvn -version
```

## Project Setup

Clone the repository and enter the backend directory:

```bash
git clone <repository-url>
cd restaurant-backend
cp .env.example .env
```

Review `.env` and replace development credentials where appropriate. **Never commit `.env` or production secrets.**

## Database Setup

The project uses PostgreSQL 16 through Docker Compose.

```bash
docker compose up -d db
docker compose ps
```

Default local database settings:

| Setting | Value |
|---|---|
| Database | `feedback` |
| Username | `feedback` |
| Password | `feedback` |
| Host | `localhost` |
| Port | `5432` |

The database volume persists across container restarts.

## Configuration

Copy `.env.example` to `.env`. The template documents the supported local settings, including:

| Variable group | Variables | Purpose |
|---|---|---|
| Database | `DB_URL`, `DB_USER`, `DB_PASSWORD` | PostgreSQL connection |
| Security | `JWT_SECRET`, `SUPERADMIN_EMAIL`, `SUPERADMIN_PASSWORD` | Token signing and local super-admin provisioning |
| URLs / CORS | `CORS_ORIGINS`, `PUBLIC_BASE_URL`, `FRONTEND_BASE_URL` | Browser origins and generated public links |
| AI | `AI_PROVIDER`, `AI_DAILY_LIMIT`, `AI_QUOTA_TIMEZONE` | Provider selection and quota configuration |
| Gemini | `GEMINI_API_KEY`, `GEMINI_MODEL`, `GEMINI_TIMEOUT` | Gemini client configuration |
| NVIDIA | `NVIDIA_API_KEY`, `NVIDIA_BASE_URL`, `NVIDIA_MODEL`, `NVIDIA_TIMEOUT`, `NVIDIA_MAX_OUTPUT_TOKENS` | NVIDIA client configuration |
| Email | `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` | SMTP configuration |
| Payments | `SSLCOMMERZ_SANDBOX`, `SSLCOMMERZ_STORE_ID`, `SSLCOMMERZ_STORE_PASSWORD` | SSLCommerz configuration |
| API docs | `SWAGGER_ENABLED` | Enables Swagger UI and OpenAPI |

Set `AI_PROVIDER` to `gemini` or `nvidia` and provide the matching provider credentials to enable AI summaries. Provider-specific settings are optional when that provider is not in use.

The application also supports the email API bridge settings `EMAIL_API_URL` and `EMAIL_API_SECRET`; configure them only when using that integration. Keep all API secrets outside source control.

## Running Locally

The default Spring profile is `local`. Start the application:

```bash
mvn spring-boot:run
```

The API is available at [http://localhost:8080](http://localhost:8080).

The local profile can provision a super-admin account using the configured local credentials. Flyway applies migrations at startup, and Hibernate validates the schema rather than creating or modifying tables.

## API Documentation

Swagger UI and OpenAPI are disabled by default. To enable them locally, set:

```env
SWAGGER_ENABLED=true
```

Restart the application, then open:

- Swagger UI: [http://localhost:8080/swagger-ui/index.html](http://localhost:8080/swagger-ui/index.html)
- OpenAPI JSON: [http://localhost:8080/v3/api-docs](http://localhost:8080/v3/api-docs)

## Database Migrations

Migration files are maintained in:

```text
src/main/resources/db/migration/
src/main/resources/db/migration-prod/
```

The local profile uses `migration`; the production profile uses `migration-prod`, which excludes demo seed data. Flyway records applied migrations in its schema history table. Treat migrations already applied to a deployed database as immutable; use forward-only migrations for subsequent schema changes.

## Running Tests

Run the complete test suite:

```bash
mvn test
```

Run one test class:

```bash
mvn -Dtest=BranchServiceTest test
```

## Production Profile

Activate the production profile explicitly:

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=prod
```

Production requires valid database, JWT, and CORS configuration through environment variables. The production profile uses the `migration-prod` Flyway location, disables Flyway clean operations, enables secure authentication-cookie settings, and does not automatically seed demo data.

Production super-admin provisioning requires the explicit `--provision-super-admin` application argument. Configure strong credentials before provisioning.

**Do not expose production secrets in source control, logs, or documentation.**

## Health Check

The application exposes:

```http
GET /actuator/health
```

Example:

```bash
curl http://localhost:8080/actuator/health
```

## Project Structure

Main application code is under `src/main/java/com/spiceroute/feedback/`, organized into domain packages such as `admin`, `ai`, `auth`, `branch`, `feedback`, `manager`, `menu`, `payment`, `publicapi`, `qr`, `restaurant`, `security`, `subscription`, and `table`.

Configuration and database resources are under `src/main/resources/`. Automated tests are under `src/test/java/com/spiceroute/feedback/`.

## Important Security Notes

- Do not commit `.env` files, credentials, or session-cookie files.
- Use a strong, unique JWT secret in production.
- Restrict production CORS origins to trusted frontend domains.
- Use HTTPS in production.
- Keep database and third-party API credentials outside source control.
- Never use local development credentials in production.
