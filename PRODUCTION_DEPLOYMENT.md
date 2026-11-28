# Production deployment (single VM)

This is a portfolio demo deployment, not a payment system or an uptime
guarantee. `docker-compose.prod.yml` is separate from the local development
Compose file. It publishes only TCP/UDP 443 from Caddy. MySQL, Spring Boot,
and Nginx are reachable only on the private Compose network. Named volumes
persist MySQL data and Caddy's ACME certificates/configuration.
At ingress, Caddy sends `/api/*` directly to Spring Boot and sends all other
paths to the Nginx-served React app; API and frontend share one HTTPS origin.

## Host and DNS

Use a Linux VM with Docker Engine and the Compose plugin. Point the hostname in
`SITE_ADDRESS` at the VM's public IPv4 address before startup. Permit inbound
TCP 443 and optionally UDP 443 in both the provider firewall and host firewall;
the UDP port enables HTTP/3. Caddy obtains and renews a public TLS certificate
using TLS-ALPN on port 443; HTTP-01 is explicitly disabled. The deployment
intentionally does not publish port 80. Keep the VM patched and ensure its
provider permits public port 443 and certificate issuance. Point DNS A/AAAA
records at the VM and ensure any configured IPv6 address is reachable.

## Environment and startup

Copy `ops/.env.production.compose.example` to the untracked
`ops/.env.production.compose`, replace each placeholder with unique values in
the host's secret-management workflow, and restrict file permissions. Generate
the JWT key and passwords on the host; never put real values in Git or a
tracked template. `MAIL_PASSWORD` must be an SMTP app password or provider
credential, not the Gmail account password. Set `MAIL_FROM` to a sender the
provider permits. `DB_PASSWORD` and `MYSQL_ROOT_PASSWORD` are separate.

Required values: `SITE_ADDRESS`, `MYSQL_ROOT_PASSWORD`, `DB_PASSWORD`,
`JWT_SECRET` (at least 32 random bytes), `ADMIN_EMAIL`, `ADMIN_PASSWORD`,
`MAIL_FROM`, `MAIL_USERNAME`, and `MAIL_PASSWORD`. Optional values:
`MAIL_HOST`, `MAIL_PORT`, `EMAIL_PROVIDER` (currently `smtp` or `resend` based
on configured sender), and `DEMO_CATALOG_ENABLED` (defaults to false).
`FLYWAY_BASELINE_ON_MIGRATE` also defaults to false; only use true for a
verified one-time existing-schema adoption.

From repository root, validate configuration without starting services:

```sh
docker compose --env-file ops/.env.production.compose -f docker-compose.prod.yml config --quiet
```

Build and start:

```sh
docker compose --env-file ops/.env.production.compose -f docker-compose.prod.yml up -d --build
docker compose --env-file ops/.env.production.compose -f docker-compose.prod.yml ps
```

The app uses the explicit `prod` profile, validates Hibernate mappings, and
applies Flyway migrations with baseline-on-migrate disabled. A fresh empty
volume receives V1. The app database account is created by MySQL and narrowed
by `ops/mysql/least-privilege.sql`; it has only application CRUD and migration
DDL permissions on `commercecore_db`. Do not change this user to `root`.
Set `DEMO_CATALOG_ENABLED=true` only on a fresh deployment when example
products are desired; the seeder is designed to avoid replacing existing
catalog rows.

Authentication endpoints have conservative per-IP limits held in backend
process memory. This is suitable as a single-instance abuse speed bump, not a
distributed rate limiter; restarts reset counters and multiple app replicas do
not share them. Do not scale out without moving these limits to shared storage
or an ingress-level limiter.

## Existing database adoption and migration validation

Do not point this production compose stack at an existing schema until a
verified backup exists and the existing tables, columns, indexes, constraints,
and enum definitions have been compared with the Flyway schema. Existing
pre-Flyway databases may need a one-time Flyway baseline at version 1, but
production defaults to `false` so this does not happen accidentally. Follow
the database adoption steps in `DEPLOYMENT.md`; validate against a disposable,
isolated MySQL 8.4 database/volume first. Never test V1 against the local
database or a production volume. A fresh isolated validation should:

1. Start a separately named temporary MySQL 8.4 instance with a new temporary
   volume and non-reused credentials; do not use the production compose project
   or its volume names.
2. Run Flyway against that disposable empty database with baseline disabled.
3. Start the backend with `prod` profile and verify Hibernate validation and
   health readiness, then inspect the schema and migration history read-only.
4. Tear down only that explicitly named disposable project and volume after
   saving test output. This procedure has not been run as part of this change.

MySQL's `MYSQL_USER` setup and the privilege initialization script run only
when MySQL initializes a fresh data directory. For an existing database or
volume, first create or verify a dedicated app account and grant equivalent
scoped privileges through a reviewed DBA operation; do not assume the init
script updates an existing account. After backup and schema verification, set
`FLYWAY_BASELINE_ON_MIGRATE=true` for exactly the first startup, confirm Flyway
records baseline version 1, then set it back to false.

For upgrades, back up first, review the migration SQL, validate it on a clone,
deploy the same image/version consistently, and inspect health and logs. Do
not use `ddl-auto=update`. A failed schema migration may require restoring the
pre-upgrade backup; database rollback is not generally achieved by reverting
the application image alone.

## Backup, restore, and rollback

Take an encrypted, off-VM backup before upgrades and at a regular interval.
On the VM, use a protected shell environment for the DB password; never put a
password in the command line or a committed script. Example dump command (the
output path should be access-restricted and encrypted after creation):

```sh
docker compose --env-file ops/.env.production.compose -f docker-compose.prod.yml exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysqldump --single-transaction --routines --triggers -uroot commercecore_db' > commercecore-$(date -u +%Y%m%dT%H%M%SZ).sql
```

Protect shell history and the resulting file; prefer a host secret manager and
an encrypted backup destination. Verify backup integrity periodically by
restoring into a newly created isolated database/volume and checking Flyway
history and application reads. For an actual recovery, stop writes by placing
the site in maintenance mode, preserve the failed volume, restore into a new
isolated volume/database first, validate it, then point the app to the
recovered data. Never overwrite the only backup or original volume during
recovery. Keep the prior application image available for application rollback;
coordinate it with any schema migration compatibility.

For a restore drill, start a separately named temporary MySQL 8.4 instance
with a new temporary volume and create an empty test database there. Import
only into that temporary instance, supplying its password through a protected
host secret mechanism (not on the command line):

```sh
docker exec -i <temporary-mysql-container> sh -c 'MYSQL_PWD="$RESTORE_DB_ROOT_PASSWORD" exec mysql -uroot "$RESTORE_DATABASE"' < commercecore-backup.sql
```

Do not substitute the production MySQL container or database for either
placeholder. This restore drill leaves the production database untouched.

## Health, logs, and credential rotation

Check `https://<SITE_ADDRESS>/_health` for ingress and
`docker compose ... ps` for service health. The private backend actuator only
exposes health; no host port is published. Logs use bounded Docker json-file
rotation. Monitor free disk space because named volumes and backups can still
fill a free VM.

Rotate credentials after any suspected exposure and before a public launch:

1. Replace `JWT_SECRET` (this invalidates existing JWTs), rotate admin and
   SMTP credentials, and rotate both MySQL passwords.
2. Update the DB account password in MySQL and deployment environment in a
   coordinated maintenance window; restarting alone does not change the DB
   account's stored password.
3. Remove old provider credentials, verify email delivery and admin login,
   and retain no credential in Git history or build artifacts.

## Cost and availability limits

The Compose stack itself is open-source software and has no license charge.
Public hosting is only zero recurring cost if the selected provider's current
free allowance covers the VM, storage, bandwidth, and public IPv4. Free offers
can require a payment card, have regional capacity limits, or change; a free
hostname and domain registration may not be included. Persistent disks,
snapshots, outbound traffic, and static IPv4 can incur charges. Set provider
budgets/alerts, verify current terms before provisioning, and avoid paid
resources. A single free VM has no redundancy or guaranteed 24/7 uptime.
