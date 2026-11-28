# CommerceCore

[![CommerceCore CI/CD](https://github.com/prem0312/CommerceCore/actions/workflows/ci-cd.yml/badge.svg?branch=main)](https://github.com/prem0312/CommerceCore/actions/workflows/ci-cd.yml)

CommerceCore is a full-stack e-commerce platform with a React storefront and a Spring Boot API. It combines email-verified authentication and role-based access with transactional checkout, concurrency-safe stock reservation, and inventory restoration on cancellation.

**[Live storefront](https://commercecore-web.onrender.com)** · **[API health](https://commercecore-api-j68a.onrender.com/api/actuator/health)** · **[GitHub repository](https://github.com/prem0312/CommerceCore)**

The Render Free API can spin down after inactivity. Budget approximately **2–3 minutes** for the first catalog load after a cold start. If necessary, open the health endpoint and revisit the storefront when it returns `UP`. Startup times vary. The backend root returns HTTP 404 by design because the app serves under `/api`. Use the health endpoint above for availability checks. [Render free-tier behavior](https://render.com/docs/free)

## Features

| Area | Implemented capabilities |
| --- | --- |
| Customer | Registration, email verification, sign-in and password reset, product browsing with search and filters, cart, wishlist, saved addresses, simulated cash-on-delivery checkout, order history and eligible cancellations |
| Administrator | Product and category management, paginated customer listing, order status management, simulated refund status, and sales and order analytics |
| Backend | JWT access and refresh tokens, BCrypt password hashing, customer and admin authorization, ownership checks, transactional checkout, guarded stock updates, idempotent cancellation, Jakarta Validation, authentication rate limiting, Flyway migrations, and sanitized production error responses |

## Technology stack

| Layer | Stack |
| --- | --- |
| Backend | Java 21, Spring Boot 3.3.2, Spring Security, Spring Data JPA, Hibernate |
| Frontend | React 19, Vite 6, Redux Toolkit 2, React Router 7, Axios |
| Data | PostgreSQL 16, Flyway 11.15.0 |
| Delivery | Docker and Compose, GitHub Actions, Render Static Site and Docker Web Service, Neon, Resend |

The browser loads the static frontend from Render and calls the Spring Boot API over HTTPS. The API owns access to Neon PostgreSQL and submits transactional email through Resend. See the [architecture and diagrams](docs/ARCHITECTURE.md) and [deployment guide](RENDER_DEPLOYMENT.md).

## Getting started

Install Git, Java 21, Maven 3.9, Node.js 22 with npm, and Docker with Compose v2. Commands below use Bash.

```bash
git clone https://github.com/prem0312/CommerceCore.git
cd CommerceCore
cp .env.postgres.example .env.postgres.local
```

In `.env.postgres.local`, set unique local values for `POSTGRES_BOOTSTRAP_PASSWORD`, `DB_PASSWORD`, and `ADMIN_PASSWORD`. Set `JWT_SECRET` to Base64-encoded random bytes (at least 32 bytes, for example from `openssl rand -base64 32`). Set `DEMO_CATALOG_ENABLED=true` to seed sample products. Configure a local SMTP catcher or an authorized sending account if you want to exercise signup and password reset. Keep local secrets out of Git.

### PostgreSQL and backend in Docker

```bash
docker compose --env-file .env.postgres.local -f docker-compose.postgres.yml up --build -d
docker compose --env-file .env.postgres.local -f docker-compose.postgres.yml ps
```

PostgreSQL listens on `127.0.0.1:5544`, and the backend serves `http://localhost:8180/api`. PostgreSQL initializes the `commercecore_app` role on first volume creation. Flyway applies the [PostgreSQL migration](commercecore-backend/src/main/resources/db/postgresql/V1__initial_schema.sql) on backend startup, then Hibernate validates the schema.

### Run the backend directly with Maven

As an alternative to the Compose backend, start just the database from the repository root.

```bash
docker compose --env-file .env.postgres.local -f docker-compose.postgres.yml up -d postgres
```

Export local values based on the [backend environment example](commercecore-backend/.env.example). Use `DB_URL=jdbc:postgresql://127.0.0.1:5544/commercecore`, `DB_USERNAME=commercecore_app`, and `SERVER_PORT=8180`. Match `DB_PASSWORD` to your local Compose configuration and provide the JWT and bootstrap admin settings.

```bash
cd commercecore-backend
mvn spring-boot:run
```

### Run the frontend

From the repository root, open another terminal. The [frontend environment example](commercecore-frontend/.env.example) shows optional overrides. By default Vite proxies `/api` to the local backend on port 8180.

```bash
cd commercecore-frontend
npm ci
npm run dev
```

Open `http://localhost:5173`. To stop Compose and keep the database volume, run `docker compose --env-file .env.postgres.local -f docker-compose.postgres.yml down` from the repository root.

### Tests and release builds

- Backend tests require a **fresh disposable PostgreSQL 16 database**. Export `TEST_DB_URL`, `TEST_DB_USERNAME`, and `TEST_DB_PASSWORD`, then run `mvn -B clean verify` in `commercecore-backend`. Integration tests write committed fixture data and mock mail delivery.
- From `commercecore-backend`, build the deployable JAR with `mvn -B package -DskipTests`.
- From `commercecore-frontend`, run `npm ci`, `npm run lint`, and `VITE_API_BASE_URL=https://commercecore-api-j68a.onrender.com/api npm run build` for the deployed frontend target. Vite writes to `dist/`. Use a local API URL for local build verification.
- GitHub Actions validates Compose, runs backend tests against PostgreSQL, lints and builds the frontend, and builds images on pushes to `main`. Render releases are managed separately with automatic deploys disabled in the Blueprint.

### PostgreSQL and legacy MySQL

Use PostgreSQL for the current portfolio deployment and local setup above. The legacy MySQL Compose files and migration are retained for that separate installation. See the [deployment index](docs/DEPLOYMENT.md) for the two paths.

## Demo access and limitations

- Public visitors can browse the storefront. Authenticated features require a verified customer account. The [walkthrough](docs/DEMO_WALKTHROUGH.md) uses an owner-controlled session or a disposable local environment for authenticated demonstrations. There are no published demo logins.
- The deployment targets ₹0 recurring hosting cost within Render, Neon, and Resend free-tier allowances. Cold starts and quotas affect availability. [Render limits](https://render.com/docs/free) · [Neon plans](https://neon.com/pricing) · [Resend plans](https://resend.com/pricing)
- The Resend test sender delivers only to the account-associated address. General signup and reset delivery require a verified sending domain. [Resend sender restrictions](https://resend.com/docs/knowledge-base/403-error-resend-dev-domain)
- Cash on delivery and refund states are simulated. No payment gateway is connected and no money moves.

## Documentation and license

- [Architecture](docs/ARCHITECTURE.md) · [Database reference](docs/ER-DIAGRAM.md) · [Demo walkthrough](docs/DEMO_WALKTHROUGH.md)
- [Backend guide](commercecore-backend/README.md) · [Frontend guide](commercecore-frontend/README.md) · [Render Blueprint](render.yaml)

CommerceCore builds on the inherited EliteCart application foundation recorded in the repository history, which includes backend, storefront, and admin functionality. The inherited MIT notice reads “Copyright (c) 2026 EliteCart.” Subsequent CommerceCore work is recorded in the commit history. The repository retains its [MIT license and copyright notice](LICENSE).
