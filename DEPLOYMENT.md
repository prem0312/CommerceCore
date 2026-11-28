# CommerceCore deployment

For the current Render and PostgreSQL setup, see [Render Portfolio Deployment](RENDER_DEPLOYMENT.md). This guide covers the legacy MySQL deployment. Build its backend with Maven profile `legacy-mysql` (Docker build argument `MAVEN_ARGS=-Plegacy-mysql`).

## Local Compose

Local Compose keeps its MySQL service and defaults the backend to the `docker,mysql`
profile. Flyway baselines a non-empty pre-Flyway schema at version 1, then
Hibernate validates it. A new empty database receives `V1__initial_schema.sql`.
No table-creation migration is run against a non-empty schema after it has been
baselined. Review the schema target and keep a backup before starting a new
version against any existing database.

The repository's existing CommerceCore database was inspected read-only while
preparing V1. It was not baselined or migrated as part of this change.

## Existing database adoption

For an existing database, first take a database backup and compare its tables,
columns, indexes, enum definitions, and foreign keys with V1. The baseline
version must be `1`. After verifying that the database is the expected
pre-Flyway CommerceCore schema, set `FLYWAY_BASELINE_ON_MIGRATE=true` for the
first application start. Flyway records the baseline and skips V1; Hibernate
then validates the existing schema. Set the variable back to `false` after
that one-time baseline. Do not use automatic baselining for an unverified or
unrelated schema.

Fresh production databases use `SPRING_PROFILES_ACTIVE=prod,mysql` and
`FLYWAY_BASELINE_ON_MIGRATE=false`. Flyway applies V1 before Hibernate validates
the schema. Flyway migrations are versioned and must be added for future schema
changes; do not use Hibernate `update` in production.

## Render backend

Create a Docker web service with `commercecore-backend` as its service root
and `Dockerfile` as its Dockerfile. Set `PORT=8080` to match
the image's exposed port and set the HTTP health check path to
`/api/actuator/health`. Configure these variables in the Render dashboard:

| Variable | Purpose |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | `prod,mysql` |
| `PORT` | `8080` |
| `DB_URL` | Full MySQL JDBC URL, database name, and any JDBC options |
| `DB_USERNAME` | Dedicated application database user; do not use `root` |
| `DB_PASSWORD` | Application database password |
| `DB_SSL_MODE` | `VERIFY_IDENTITY` for verified TLS, or the mode required by the provider |
| `DB_SSL_TRUST_STORE_URL` | Optional Connector/J trust-store URL when the provider CA is not in the JVM trust store |
| `DB_SSL_TRUST_STORE_TYPE` | Optional trust-store type such as `JKS` or `PKCS12` |
| `DB_SSL_TRUST_STORE_PASSWORD` | Optional secret if the trust store is password protected |
| `FLYWAY_BASELINE_ON_MIGRATE` | `false` for a new production schema |
| `JWT_SECRET` | Random signing secret of at least 256 bits |
| `ADMIN_EMAIL` | Initial admin email |
| `ADMIN_PASSWORD` | Strong initial admin password |
| `FRONTEND_BASE_URL` | Deployed Cloudflare Pages origin |
| `CORS_ALLOWED_ORIGINS` | Exact deployed frontend origin, without a trailing slash |
| `EMAIL_PROVIDER` | `resend` |
| `MAIL_FROM` | Verified sender identity at Resend |
| `RESEND_API_KEY` | Resend API key; keep it in Render's secret environment settings |

The backend JDBC configuration accepts a full `DB_URL`; Connector/J TLS options
can also be supplied in that URL. The separate SSL variables configure
Connector/J's `sslMode` and optional trust store. The MySQL connector supports
`VERIFY_IDENTITY` and trust-store settings. See the
[Connector/J security properties](https://dev.mysql.com/doc/connector-j/en/connector-j-connp-props-security.html).

The Render free web service sleeps after inactivity, has an ephemeral local
filesystem, and blocks SMTP ports 25, 465, and 587. This app sends email through
Resend's HTTPS API when `EMAIL_PROVIDER=resend`; its current free plan lists
3,000 transactional emails per month with a 100-per-day limit. See [Render's
free service limits](https://render.com/docs/free) and [Resend pricing](https://resend.com/pricing).

## Cloudflare Pages frontend

Create a Pages project with `commercecore-frontend` as its root directory. Use
`npm ci && npm run build` for the build command and `dist` as the output
directory. Add the build-time variable
`VITE_API_BASE_URL=https://<render-service>.onrender.com/api`. Add the exact
Pages production origin to the backend's `CORS_ALLOWED_ORIGINS` and set the
same origin as `FRONTEND_BASE_URL`. Preview deployment origins must be added to
CORS separately if they need to call the production API.

## TiDB Cloud Starter compatibility

The schema uses MySQL protocol, `AUTO_INCREMENT`, `ENUM`, `BIT(1)`, InnoDB-style
foreign keys, and ordinary indexes. TiDB documents support for these MySQL
types and syntax; use a current MySQL-compatible TiDB Cloud Starter instance,
TLS with certificate verification, and its generated prefixed username. The
application's native monthly-sales query uses SQL `EXTRACT`.

TiDB Cloud Starter has MySQL compatibility limits and a free quota; test the
migrations and application against the chosen TiDB version before relying on
it. Its foreign-key enforcement is generally available from TiDB 8.5.0, and
the free quota is 5 GiB row storage plus 50 million request units per month.
Connections can be denied after the quota is exceeded. Review [TiDB's MySQL
compatibility](https://docs.pingcap.com/tidbcloud/mysql-compatibility/?compatibility=mysql&plan=starter),
[foreign-key support](https://docs.pingcap.com/tidbcloud/constraints/), and
[Starter quotas](https://docs.pingcap.com/tidbcloud/select-cluster-tier/?compatibility=mysql&plan=starter).

This repository has not been deployed or connected to a TiDB account.
