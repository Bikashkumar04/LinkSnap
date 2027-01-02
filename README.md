
# 🔗 LinkSnap

> A production-oriented URL Shortener built with **Spring Boot**, **React**, **PostgreSQL (Neon)**, **JWT Authentication**, and **Brevo Email Verification**.

---

# 🚀 Overview

LinkSnap is a secure, full-stack URL shortening platform inspired by Bitly. It allows users to register, verify their email, authenticate with JWT, create branded short links, generate QR codes, and monitor detailed analytics through a personal dashboard.

The project demonstrates backend engineering concepts including authentication, REST APIs, database design, Docker deployment, cloud-hosted PostgreSQL, and secure email verification.

---

# ✨ Features

## Authentication
- JWT-based stateless authentication
- BCrypt password hashing
- Email verification before first login
- Spring Security protected APIs
- User-specific dashboard

## URL Management
- Base62 URL shortening
- Custom aliases
- Link expiration
- Update/Delete links
- Personal link management

## Analytics
- Total click count
- Click history
- QR Code generation
- Individual link analytics

## Production Features
- Docker support
- Environment-based configuration
- Cloud PostgreSQL using **Neon**
- Email delivery using **Brevo SMTP**
- RESTful API architecture

---

# 🏗 Architecture

```text
React + Vite
      │
 HTTPS REST API
      │
Spring Boot
      │
Spring Security
      │
JWT Authentication
      │
Service Layer
      │
Spring Data JPA
      │
PostgreSQL (Neon)
```

---

# 🔐 Authentication Flow

```text
Register
   │
Password → BCrypt
   │
User Saved (Disabled)
   │
Brevo Verification Email
   │
Verify Email
   │
User Enabled
   │
Login
   │
JWT Generated
   │
Authorization: Bearer <token>
   │
Protected APIs
```

---

# 🛠 Tech Stack

| Layer | Technology |
|-------|------------|
| Backend | Spring Boot |
| Language | Java 21 |
| Security | Spring Security + JWT |
| ORM | Hibernate / JPA |
| Database | PostgreSQL (Neon) |
| Frontend | React + Vite + Tailwind CSS |
| Build | Maven |
| Email | Brevo SMTP |
| QR | ZXing |
| Container | Docker |

---

# 📂 Project Structure

```text
src/
 ├── config/
 ├── controller/
 ├── dto/
 ├── entity/
 ├── repository/
 ├── security/
 ├── services/
 └── resources/
```

---

# ⚙️ Local Setup

## Clone

```bash
git clone https://github.com/Bikashkumar04/LinkSnap.git
cd LinkSnap
```

## Backend Requirements

- Java 21
- Maven
- Docker (optional)
- Neon PostgreSQL database
- Brevo account

## Environment Variables

Use the `dev` profile for local development, the `test` profile with disposable PostgreSQL, and the `prod` profile for deployment. Select the profile with `SPRING_PROFILES_ACTIVE`. The `dev` profile can load a local `.env` file. Supply deployment credentials through the hosting platform's environment or secret store.

```env
# Database (Neon)
DATASOURCE_URL=
DATASOURCE_USERNAME=
DATASOURCE_PASSWORD=

# JWT
JWT_SECRET_KEY=
JWT_EXPIRATION_TIME=86400000

# Brevo SMTP
MAIL_USERNAME=
MAIL_PASSWORD=
MAIL_FROM=
# Optional SMTP overrides, defaults shown
SMTP_HOST=smtp-relay.brevo.com
SMTP_PORT=587

# URLs
FRONTEND_URL=http://localhost:5173
BACKEND_URL=http://localhost:8080
```

---

# 🌐 Production Services

## PostgreSQL — Neon

Production uses the **LinkSnap** Neon project in Singapore. In the Neon Console, open **Connect**, select the `production` branch and `neondb`, then turn off **Connection pooling**. Copy the direct hostname shown in the dialog and confirm it has no `-pooler` suffix. Flyway uses that direct connection and HikariCP handles pooling inside the app. [Neon’s Flyway guide](https://neon.com/docs/guides/flyway)

| Render variable | Value |
| --- | --- |
| `DATASOURCE_URL` | `jdbc:postgresql://YOUR_DIRECT_NEON_HOST/neondb?sslmode=require` |
| `DATASOURCE_USERNAME` | The role shown in Neon’s connection dialog |
| `DATASOURCE_PASSWORD` | The password for that role |

Enter credentials directly in Render. An empty Neon database receives the Flyway schema on startup. Existing local accounts and links require a separate data migration. Local development uses Compose PostgreSQL, and integration tests use disposable PostgreSQL.

## Email Verification — Brevo

Brevo is used as the SMTP provider to send verification emails.

Benefits:

- Reliable email delivery
- SMTP integration
- Production-ready infrastructure
- Free developer tier

---

# 🐳 Docker

### Local backend and PostgreSQL

Copy [`.env.example`](.env.example) to `.env` and set a PostgreSQL password and a Base64-encoded JWT signing key. Generate the key with `openssl rand -base64 32`. Fill in Brevo SMTP credentials to send email. Google sign-in is optional and requires both Google credentials and a registered callback.

```bash
docker compose config --quiet
docker compose up -d --build --wait
docker compose ps
curl --fail http://localhost:8080/actuator/health
docker compose logs -f backend
```

In PowerShell, use `Copy-Item .env.example .env` if `.env` does not already exist, and use `curl.exe` to run the health check. Compose exposes the backend on loopback and keeps PostgreSQL on an internal network. Flyway applies migrations on startup. The React dev server runs separately on `http://localhost:5173`.

Use `HOST_PORT` to change the published local port and set `BACKEND_URL` to match. `PORT` controls the HTTP port inside the container. `REFRESH_TOKEN_LIFETIME` accepts an ISO-8601 duration, with `P7D` as the default. It controls the session expiry and refresh cookie lifetime. Rotation retains the original session expiry.

Run `docker compose down` to stop the stack and keep database data in the Compose project's `postgres_data` volume. To create a separate stack and database, supply a different project name with `-p`, choose an unused `HOST_PORT`, and use a separate environment file with `--env-file`.

### Standalone image on Render

Use the root Dockerfile for the backend web service. Set `SPRING_PROFILES_ACTIVE=prod` and provide the three Neon datasource variables above. The app listens on Render's `PORT` and supports `/actuator/health/readiness` as the health-check path. [Render web services](https://render.com/docs/web-services)

Set `JWT_SECRET_KEY` and `JWT_EXPIRATION_TIME` in the Render environment. The latter is in milliseconds. The Compose file supplies a local default of 900,000 ms.

Set `FRONTEND_URL` to the exact frontend origin for CORS and `BACKEND_URL` to the public HTTPS API origin. Register `${BACKEND_URL}/login/oauth2/code/google` with Google. The production profile always sets Secure cookies and uses the configured public URL for callbacks and link generation. Forwarded headers are ignored by default. Only enable `FORWARD_HEADERS_STRATEGY` when a trusted proxy strips client-supplied forwarding headers.

The default Vercel and Render domains are cross-site. The backend issues Secure, SameSite=None refresh and CSRF cookies on HTTPS. Keep credentials enabled for the frontend's API requests. Browser settings that block third-party cookies can still prevent login or refresh. Frontend and API custom domains on the same site, such as `app.linksnap.com` and `api.linksnap.com`, avoid that cross-site cookie dependency. [MDN third-party cookie guide](https://developer.mozilla.org/en-US/docs/Web/Privacy/Guides/Third-party_cookies)

### Deploy with the Render Blueprint

[`render.yaml`](render.yaml) declares one free Docker web service on `main`, with automatic deploys on commits and `/actuator/health` as its health check. Render supplies `PORT`. The production profile binds to all interfaces, keeps Secure cookies enabled, and runs Flyway during startup. The Blueprint caps the JVM heap at 45% of available memory, limits Tomcat to 40 worker threads, and sets the database pool maximum to five. The Render instance's actual memory use still needs verification after deployment. [Render Blueprint reference](https://render.com/docs/blueprint-spec) · [Render port binding](https://render.com/docs/web-services#port-binding)

1. Confirm the direct connection details for the `production` branch in Neon. The database role needs permission to run Flyway migrations. The Blueprint creates only the backend service.
2. Once these changes are approved and pushed, open **New → Blueprint** in the Render dashboard and select `Bikashkumar04/LinkSnap` on `main`. Review the proposed resource list and confirm it contains just the free Web Service.
3. Fill in the prompted secrets below. The Blueprint sets `COOKIE_SECURE=true` and the public frontend and backend origins for this deployment. Verify those origins in Render after syncing the Blueprint, or set them in the service’s Environment settings if the service is managed manually. Use the direct Neon JDBC URL with `sslmode=require` and supply credentials separately. Confirm the target branch before starting the app because Flyway applies migrations at startup. [Neon’s Flyway guide](https://neon.com/docs/guides/flyway)
4. Optionally add `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET` in the service's Environment settings. Set `GOOGLE_FRONTEND_CALLBACK_URL` only if the frontend uses a different path from its default. Register the backend's exact HTTPS callback `/login/oauth2/code/google` in Google Cloud.
5. After deploy, run `curl --fail https://YOUR_BACKEND_HOST/actuator/health` and check for `"status":"UP"`. In the Render logs, confirm Flyway completed and the app bound to the supplied port. From the frontend's configured origin, verify registration and Brevo delivery, password reset, login and refresh, Google login and linking if enabled, and a generated short link.

| Blueprint setting | Value |
| --- | --- |
| `DATASOURCE_URL`, `DATASOURCE_USERNAME`, `DATASOURCE_PASSWORD` | Direct Neon JDBC URL with `sslmode=require` and separate role credentials |
| `JWT_SECRET_KEY` | Base64-encoded random key of at least 32 bytes |
| `BREVO_API_KEY` | Brevo transactional HTTP API key |
| `MAIL_FROM` | An authorized sender email in Brevo |
| `FRONTEND_URL` | Exact HTTPS frontend origin for CORS and the default OAuth completion URL |
| `BACKEND_URL` | Public HTTPS API origin for verification emails, Google callbacks, and short links |

Free web services can cold-start after 15 minutes of inactivity and block standard outbound SMTP ports. The Blueprint selects the Brevo HTTP API over HTTPS. Local Docker keeps SMTP by default, and an SMTP-capable deployment can select `MAIL_TRANSPORT=smtp` with `MAIL_USERNAME`, `MAIL_PASSWORD`, and `MAIL_FROM`. Keep real values in the hosting platform's environment and your ignored local files. [Render free-tier limits](https://render.com/docs/free) · [Brevo transactional email setup](https://developers.brevo.com/docs/send-a-transactional-email)

---

# 📡 REST APIs

## Authentication

- POST /auth/register
- POST /auth/login
- GET /auth/verify

### Account management

| Endpoint | Authentication | JSON fields |
| --- | --- | --- |
| `POST /auth/resend-verification` | Public | `email` |
| `POST /auth/forgot-password` | Public | `email` |
| `POST /auth/reset-password` | Reset token | `token`, `newPassword` |
| `POST /auth/change-password` | Bearer access token | `currentPassword`, `newPassword` |
| `POST /auth/logout-all` | Bearer access token | None |

Call `GET /auth/csrf` first. Keep its `XSRF-TOKEN` cookie and send the response's `token` value in the `X-XSRF-TOKEN` header on each POST. Import the [Postman collection](postman/LinkSnap-Account-Management.postman_collection.json) to test the routes. Set its variables locally and use a disposable account with access to its inbox.

Verification links expire after 24 hours and reset links after 30 minutes. Both email request endpoints use a 60-second cooldown. The reset email points to `FRONTEND_URL/reset-password#token=...`. Copy the token from the link into Postman when testing the backend directly. After a reset, password change, or logout-all, sign in again to obtain new tokens.

Flyway initializes an empty PostgreSQL database on startup. For a pre-Flyway database that already matches the V1 schema, verify the target database, then set `SPRING_FLYWAY_BASELINE_ON_MIGRATE=true` for the first migration startup. This records V1 as the baseline and applies subsequent migrations. Remove the setting after that run. Hibernate validates the schema at startup.

### Security and local verification

- Protected APIs return HTTP 401 for expired, malformed, or invalid access tokens and for disabled accounts. Password changes, resets, and logout-all revoke access and refresh tokens across devices.
- Private link data, analytics, and QR routes require ownership. Missing links and links owned by another account both return HTTP 404. Public short links still redirect without authentication.
- Set `COOKIE_SECURE=true` on HTTPS deployments. The HttpOnly refresh cookie is scoped to `/auth`, and the CSRF cookie is scoped to `/`. Both use SameSite=None with Secure on HTTPS and SameSite=Lax for local HTTP. Credentialed CORS requests are allowed only from `FRONTEND_URL`. The frontend still sends the token from `GET /auth/csrf` in the `X-XSRF-TOKEN` header.
- Expired refresh, reset, and verification tokens are cleaned up at minute 15 of each hour in UTC. Override the schedule with `APP_AUTH_CLEANUP_CRON` or use `-` to disable it. Rotated refresh tokens are retained through the family's fixed expiry, so reuse can still revoke active successors.

Run the security integration suite against a fresh, disposable local PostgreSQL database named `linksnap_test` or `linksnap_test_*`. Set the usual datasource and application variables, then run the following in PowerShell.

```powershell
$env:LINKSNAP_SECURITY_TESTS = 'true'
$env:COOKIE_SECURE = 'true'
$env:APP_AUTH_CLEANUP_CRON = '-'
.\mvnw.cmd test
```

The suite starts the HTTP server on an available port and invokes cleanup directly. Use separate test credentials and dispose of the database when finished. The backend uses synchronous mail delivery, so public email-request latency can differ. Refresh-token reuse revokes the affected refresh family; access tokens already issued to that family expire on their normal schedule unless all account sessions are explicitly revoked.

### Google sign-in

Set `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET` to enable Google Sign-In. Keep both in your environment or deployment secret store. Set `BACKEND_URL` to the public backend origin and register its exact callback URL in your Google OAuth web application. For local testing, register `http://localhost:8080/login/oauth2/code/google`. The backend requests only `openid`, `email`, and `profile`.

| Setting | Purpose |
| --- | --- |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | Enable the Google authorization and callback routes when both are set |
| `GOOGLE_FRONTEND_CALLBACK_URL` | Fixed frontend redirect, defaulting to `FRONTEND_URL/auth/google/callback` |
| `COOKIE_SECURE` | Set to `true` on HTTPS deployments |

To test in a browser, open `GET /oauth2/authorization/google` on the backend and complete Google's sign-in. The callback sets the LinkSnap `refresh_token` cookie and redirects to the configured frontend with `status=signed-in`. The redirect contains no credentials. The frontend can call `GET /auth/csrf`, then `POST /auth/refresh` with the cookies and CSRF header to obtain a LinkSnap access token. The frontend callback page may not be deployed yet. You can inspect the redirect and cookie in your browser's network panel.

If the verified Google email belongs to an existing enabled password account, the callback redirects with `status=link-required`. Sign in to that LinkSnap account and explicitly send `POST /auth/google/link` with its bearer access token, the CSRF header, and the temporary session cookie from the same browser. The Google proof expires after five minutes and can be submitted once. After a successful link, repeat Google sign-in to verify it. A failed Google callback redirects with `status=failed`.

For a failed production callback, find `Google sign-in failed: reason=` in the backend logs. `authorization_request_not_found` indicates that the callback did not match a stored OAuth request. Start sign-in again in the same browser and check that the callback includes the session cookie. For `invalid_client`, verify that the Render client ID and secret belong to the same Google OAuth web client. For `invalid_grant`, start a fresh sign-in and confirm that Google Cloud lists the exact public backend callback URL. Share only the reason code when troubleshooting.

Google identities are stored in `oauth_accounts` and keyed by Google's stable subject identifier. Flyway V5 preserves existing password hashes and allows Google-only users to have no local password. Google-only users sign in through Google. Password recovery returns the generic response for these accounts, and password changes require an existing local password. An existing password still works after linking Google.

Spring Security verifies the OAuth state and OpenID Connect nonce, and the authorization code exchange uses PKCE. The short-lived browser session holds authorization state and pending link proof. LinkSnap APIs continue to use JWTs and LinkSnap refresh tokens. Automated tests use a loopback OIDC provider and disposable PostgreSQL. A deployment with multiple backend instances needs routing affinity for the short-lived OAuth session.

## URL Management

- POST /url-mapping/shorten
- GET /url-mapping/my-links
- GET /url-mapping/{id}
- PUT /url-mapping/{id}
- DELETE /url-mapping/{id}

`GET /url-mapping/my-links` and `GET /url-mapping/{id}/click-history` return JSON arrays with up to 50 items by default. Send zero-based `page` and `size` parameters for more results and read the `X-Has-Next-Page` response header. Size is limited to 100 and offset to 100,000. Links are newest ID first, and click events are newest timestamp first with ID as a tie-breaker. Existing clients that used a single request for the complete list must add pagination.

Destinations must be absolute HTTP or HTTPS URLs. Duplicate aliases return HTTP 409, unknown links return 404, and expired links return 410. Expired links and their analytics remain visible to owners. Deleting a link deletes its click history. V6 repairs known counter undercounts from stored click events and leaves old incomplete link rows in the database, where they are excluded from user-facing queries.

## Production operations

- The `prod` profile uses Secure cookies, structured console logs, graceful shutdown, and disabled SQL statement logging. Put the backend behind HTTPS. Verify the frontend origin, Google callback URLs, and SMTP delivery in the deployment environment.
- Production Hikari defaults to a maximum of five connections, a minimum of zero idle connections, and a 30-second acquisition timeout. Override these with `DB_POOL_MAX_SIZE`, `DB_POOL_MIN_IDLE`, and `DB_POOL_CONNECTION_TIMEOUT_MS` based on Neon's connection budget across replicas.
- Public Actuator health endpoints are `/actuator/health`, `/actuator/health/liveness`, and `/actuator/health/readiness`. Readiness checks PostgreSQL. The responses omit component details and other Actuator endpoints are disabled.
- Production defaults to 60 public auth requests and 600 public redirects per minute per immediate peer address, per instance. Use `AUTH_RATE_LIMIT_PER_MINUTE` and `REDIRECT_RATE_LIMIT_PER_MINUTE` to tune them. The backend ignores client-supplied forwarding headers by default. With a reverse proxy, clients can share one backend bucket. Set limits with this topology in mind and apply per-client limits at the trusted edge if needed.
- Flyway applies V6 during startup. It adds two indexes, reconciles counters, and changes the click foreign key to cascade. Test the migration on a staging copy and plan a migration window for larger tables. For an existing schema without Flyway history, use the explicit one-time baseline procedure above.

### Query-plan measurements

On disposable PostgreSQL 18.1 with 100,000 links and 201,000 click events, `EXPLAIN (ANALYZE, BUFFERS)` reported the following for one run. The buffer figures are the execution plan's shared-buffer accesses. Timing varies with cache state and workload.

| Query | V5 | V6 |
| --- | ---: | ---: |
| First 51 links for one owner | 20.531 ms, 823 buffers | 0.785 ms, 57 buffers |
| First 51 click events for one link | 159.772 ms, 1,325 buffers | 0.375 ms, 5 buffers |
| Exact short-code lookup | 4 buffers | 4 buffers |

The first query changed from scanning the primary-key index and filtering out unrelated rows to scanning the owner index. The second changed from a parallel table scan and sort to an ordered index lookup. Short-code lookups keep using the existing unique index. Redirect writes combine the increment and event insert into one database statement.

## Analytics

- GET /url-mapping/{id}/analytics
- GET /url-mapping/{id}/click-history
- GET /url-mapping/{id}/qr

---

# 🔒 Security

- JWT Authentication
- Stateless Sessions
- BCrypt Password Encoding
- Email Verification
- CORS Configuration
- Environment Variables
- Protected REST APIs

---

# 🚀 Deployment

Frontend:
- Netlify or Vercel

Backend:
- Render / Railway / VPS

Database:
- Neon PostgreSQL

Email:
- Brevo SMTP

Container:
- Docker

---

# 📈 Future Roadmap

- Refresh Tokens
- Role-Based Authorization
- Redis Cache
- Rate Limiting
- Swagger/OpenAPI
- Unit Tests
- Integration Tests
- CI/CD
- Kubernetes

---

# 👨‍💻 Author

**Bikash Kumar**

GitHub: https://github.com/Bikashkumar04

LinkedIn: Add your LinkedIn profile

---

# 📄 License

MIT License
