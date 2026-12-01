# SpiceRoute Backend

Backend API for **SpiceRoute**, a multi-tenant restaurant feedback management system built with Spring Boot, Java, and PostgreSQL.

## Technology Stack

- Java 21
- Spring Boot 3.5.16
- Maven
- Spring Security
- Spring Data JPA / Hibernate
- PostgreSQL 16
- Flyway database migrations
- JWT-based authentication with refresh-token rotation
- Springdoc OpenAPI
- Gemini API for AI-powered feedback summaries
- ZXing and OpenPDF for QR code generation and PDF exports

## Prerequisites

Install the following:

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
```

Create your local environment file:

```bash
cp .env.example .env
```

Review `.env` and change the development credentials if necessary.

**Never commit `.env` or production secrets.**

## Database Setup

The project uses PostgreSQL 16 through Docker Compose.

Start the database:

```bash
docker compose up -d db
```

Check its status:

```bash
docker compose ps
```

Default local database configuration:

| Setting | Value |
|---|---|
| Database | `feedback` |
| Username | `feedback` |
| Password | `feedback` |
| Host | `localhost` |
| Port | `5432` |

The database volume is persistent across container restarts.

## Environment Variables

| Variable | Purpose |
|---|---|
| `DB_URL` | PostgreSQL JDBC connection URL |
| `DB_USER` | Database username |
| `DB_PASSWORD` | Database password |
| `JWT_SECRET` | JWT signing secret |
| `SUPERADMIN_EMAIL` | Local super-admin email |
| `SUPERADMIN_PASSWORD` | Local super-admin password |
| `CORS_ORIGINS` | Comma-separated allowed frontend origins |
| `PUBLIC_BASE_URL` | Base URL used in generated QR codes |
| `GEMINI_API_KEY` | Optional Gemini API key |
| `GEMINI_MODEL` | Gemini model name |
| `GEMINI_TIMEOUT` | Gemini request timeout in seconds |
| `AI_DAILY_LIMIT` | Daily AI usage limit |
| `AI_QUOTA_TIMEZONE` | Time zone used for AI quota calculations |
| `SWAGGER_ENABLED` | Enables or disables Swagger documentation |

The `.env.example` file contains the default local configuration.

Gemini is optional. Without a valid API key, AI summary requests will not be available.

## Running Locally

The default Spring profile is `local`.

Start the application:

```bash
mvn spring-boot:run
```

The API runs at:

```text
http://localhost:8080
```

The local profile automatically provisions a super-admin account when one does not already exist, using the configured local super-admin credentials.

Flyway applies database migrations automatically during application startup. Hibernate validates the schema rather than creating or modifying tables.

## API Documentation

Swagger UI and OpenAPI endpoints are disabled by default.

To enable them locally, set:

```env
SWAGGER_ENABLED=true
```

Then restart the application.

Swagger UI:

```text
http://localhost:8080/swagger-ui/index.html
```

OpenAPI specification:

```text
http://localhost:8080/v3/api-docs
```

## Database Migrations

Migration files are located in:

```text
src/main/resources/db/migration/
src/main/resources/db/migration-prod/
```

The local profile uses the standard migration directory.

The production profile uses `migration-prod`, which intentionally excludes demo seed data.

Flyway tracks applied migrations in its schema history table.

## Running Tests

Run the complete automated test suite:

```bash
mvn test
```

Run a specific test class:

```bash
mvn -Dtest=BranchServiceTest test
```

## Smoke-Test Scripts

The repository includes these shell scripts:

```text
scripts/
├── day2-step1-smoke-test.sh
├── day2-step2-analytics-test.sh
├── step3-smoke-test.sh
└── step4-smoke-test.sh
```

Run a script from the backend root using Git Bash:

```bash
bash scripts/day2-step1-smoke-test.sh
```

Review each script before execution and ensure the application and required test data are available.

## Production Profile

The production profile is activated explicitly:

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=prod
```

Production requires these environment variables:

```env
DB_URL=
DB_USER=
DB_PASSWORD=
JWT_SECRET=
CORS_ORIGINS=
```

Use strong production credentials and a securely generated JWT secret.

Production configuration:

- Uses the `migration-prod` Flyway location.
- Disables Flyway clean operations.
- Requires database and security configuration through environment variables.
- Enables Secure, HttpOnly authentication cookies.
- Uses `SameSite=Strict`.
- Keeps Swagger disabled unless explicitly enabled.
- Does not automatically seed demo data.

Production super-admin provisioning requires the explicit `--provision-super-admin` application argument. Configure strong credentials before provisioning.

**Do not expose production secrets in source control, logs, or documentation.**

## Health Check

The application exposes an actuator health endpoint:

```text
GET /actuator/health
```

Example local request:

```bash
curl http://localhost:8080/actuator/health
```

## Project Structure

```text
src/
├── main/
│   ├── java/com/spiceroute/feedback/
│   │   ├── admin/
│   │   ├── ai/
│   │   ├── auth/
│   │   ├── branch/
│   │   ├── feedback/
│   │   ├── manager/
│   │   ├── publicapi/
│   │   ├── qr/
│   │   ├── restaurant/
│   │   ├── security/
│   │   └── table/
│   └── resources/
│       ├── db/migration/
│       ├── db/migration-prod/
│       ├── application.yml
│       └── application-prod.yml
└── test/
```

## Related Files

- `.env.example` — local environment-variable template
- `docker-compose.yml` — PostgreSQL configuration
- `erd.mmd` — database entity relationship diagram
- `pom.xml` — Maven dependencies and build configuration
- `.gitignore` — ignored local and generated files

## Important Security Notes

- Do not commit `.env` files, credentials, or session-cookie files.
- Use a strong, unique JWT secret in production.
- Restrict production CORS origins to trusted frontend domains.
- Use HTTPS in production.
- Keep database credentials outside source control.
- Do not use local development credentials in production.
