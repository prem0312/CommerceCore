# Render portfolio deployment

CommerceCore runs as a Render Static Site for React and a free Docker Web Service for Spring Boot. A separate PostgreSQL 16 database such as Neon holds application data. Resend delivers registration, reset, and order emails over HTTPS. This setup starts with an empty PostgreSQL database. Existing MySQL data stays with the legacy installation.

The Blueprint in `render.yaml` describes the two Render services, disables automatic deploys, and uses `/api/actuator/health` for the backend health check. It has no database resource. For manual setup, use `commercecore-backend` as the Docker service root and `commercecore-frontend` as the static site root. Build the static site with `npm ci && npm run build`, publish `dist`, and configure a rewrite from `/*` to `/index.html` for React Router. [Render Blueprint reference](https://render.com/docs/blueprint-spec)

## Backend environment

Use the Render environment settings for these values.

| Variable | Value |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | `prod` |
| `DB_URL` | PostgreSQL JDBC URL shown below |
| `DB_USERNAME`, `DB_PASSWORD` | Database role and password |
| `JWT_SECRET` | Base64-encoded secret from at least 32 cryptographically random bytes |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | Initial administrator credentials. Use a lowercase email address and a unique password |
| `FRONTEND_BASE_URL`, `CORS_ALLOWED_ORIGINS` | Exact HTTPS frontend origin, such as `https://commercecore-web.onrender.com`, without a trailing slash |
| `RESEND_API_KEY` | Server-side Resend sending key |
| `MAIL_FROM` | Sender on the verified Resend domain, such as `orders@updates.example.com` |
| `DEMO_CATALOG_ENABLED` | `false` by default. Set `true` to seed the portfolio catalog |

Use a **direct** Neon endpoint with a dedicated database role that owns the new database and can create objects in its schema. Flyway and Hikari share the direct connection settings, with at most five pooled connections. Use the endpoint hostname and database name from the Neon dashboard. Enter the username and password separately.

```properties
DB_URL=jdbc:postgresql://<host>/<database>?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory
```

`verify-full` verifies both the certificate and hostname using the Java trust store with this factory. The installed pgJDBC driver interprets the value system for sslrootcert as a file path. Use the Java SSL factory in the URL above. You can append &connectTimeout=10&socketTimeout=30 for bounded JDBC timeouts. Flyway applies the PostgreSQL migration on startup and Hibernate validates the resulting schema. Use a fresh database and leave baseline-on-migrate disabled. [pgJDBC TLS configuration](https://jdbc.postgresql.org/documentation/ssl/) [Neon connection security](https://neon.com/blog/postgres-needs-better-connection-security-defaults)

Render supplies `PORT`. The backend binds to `0.0.0.0` and serves APIs under `/api`. The backend root returns HTTP 404 by design. Check `/api/actuator/health` for availability. Production disables Swagger and exposes health status without component details. Production ignores forwarded headers and the authentication limiter keys each endpoint by the socket peer. Users behind the same proxy can share limits, including five registration attempts per hour per peer. Render documents that public Cloudflare ingress supplies `CF-Connecting-IP`, while private traffic can bypass Cloudflare on service types that accept it. The intended Free web service cannot receive Render private-network traffic. Keep header trust disabled until the deployed ingress path is confirmed. The leftmost `X-Forwarded-For` value can be supplied by the caller. [Render ingress and header behavior](https://render.com/articles/host-pocketbase-on-render) [Render Free networking limits](https://render.com/docs/free)

The image runs as an unprivileged user with Java 21, Serial GC, a 45% maximum heap target (about 230 MiB at a 512 MiB limit), two JVM processors, and 512 KiB Java thread stacks. Production caps Tomcat at 32 worker threads. Render may spin down the API when idle. The frontend allows up to 60 seconds per request and retries one failed read. Submit actions manually after a failed request. Watch resource usage during the hosted smoke test. [Render free instance limits](https://render.com/docs/free)

## Frontend environment

Set only the public API base URL on the static site, for example `VITE_API_BASE_URL=https://commercecore-api-j68a.onrender.com/api`. Rebuild the site after changing it. Keep JWT, database, and mail credentials in backend settings. The browser sends the access token as a bearer header, and both the API and token refresh use the configured backend URL.

## Transactional email

Verify a domain or subdomain you control in Resend and publish the required SPF and DKIM records. Set `MAIL_FROM` to an address on that verified domain. Use a sending API key scoped to the domain when available. Production uses the existing HTTPS sender and still requires verification before login. Automated tests replace the sender with a mock. Resend lists 100 transactional emails per day and 3,000 per month on its Free plan. All registration, reset, and order messages use that allowance. [Resend verified domains](https://resend.com/docs/dashboard/domains/introduction)

[Resend Free pricing](https://resend.com/pricing)

Resend's `onboarding@resend.dev` sender is limited to the email address associated with the Resend account. Arbitrary customers can receive verification mail on the Free plan once you verify a sending domain. Existing DNS access to an owned domain or an authorized delegated subdomain can eliminate the need to buy a new domain. Without a verifiable domain, use the default sender for an owner-only trial or keep the portfolio to a storefront walkthrough and local mocked signup and reset. Delay public signup until you can deliver verification mail. [Resend test sender restrictions](https://resend.com/docs/knowledge-base/403-error-resend-dev-domain)

## First deployment

1. After explicit release authorization, commit and push the reviewed release. Let repository CI complete.
2. Prepare an empty PostgreSQL 16 database on Neon's Free plan and a dedicated role with schema creation rights. Copy the direct hostname, database name, role, and password into the Render backend settings as described above.
3. Verify the Resend sending domain and create a sending key. An owner-only smoke deployment can use the Resend test sender with its recipient restriction.
4. Review the Render Blueprint before applying it. Confirm one Free Docker Web Service, one Static Site, and no additional resources. Enter the backend variables and set `VITE_API_BASE_URL` to the assigned backend HTTPS URL ending in `/api`. Use the assigned frontend HTTPS origin for `FRONTEND_BASE_URL` and `CORS_ALLOWED_ORIGINS`. Render can initiate the first deploy when services are created. Keep auto-deploy disabled and update any assigned URL that differs from your initial value before manually redeploying the affected service.
5. Check Flyway startup, schema validation, and `/api/actuator/health`, then reload a nested frontend route and check CORS and bearer-authenticated requests. After separately authorizing live email, exercise registration and password reset with an address you control. Place and cancel a simulated order, and observe cold starts and rate-limit behavior before public launch.

The Free plan is subject to usage allowances. Review workspace usage and billing settings before deploying. [Render free instance limits](https://render.com/docs/free)

## Legacy MySQL and VM deployment

The original MySQL migration remains at `db/migration/V1__initial_schema.sql`. The legacy Compose files build with `-Plegacy-mysql` and add the `mysql` Spring profile, which selects the original migration location and JDBC dialect. Follow the existing [VM guide](PRODUCTION_DEPLOYMENT.md) or the [legacy deployment guide](DEPLOYMENT.md) for that installation. Its migration history and database stay separate from the PostgreSQL deployment.
