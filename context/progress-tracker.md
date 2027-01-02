# LinkSnap progress

## Backend account management

- [x] Resend verification email
- [x] Forgot password
- [x] Reset password
- [x] Change password
- [x] Logout from all devices
- [x] Verify the five endpoints together with disposable PostgreSQL and Postman
- [x] Review, commit, and push the account-management changes

Verified 42 HTTP checks, the Postman collection, and the Spring Boot context test.
Flyway was tested with both an empty database and an existing V1 schema.
See the README for the first startup of a database created before Flyway.

## Essential security hardening

- [x] Handle expired, malformed, and invalid access tokens
- [x] Enforce disabled-account rejection
- [x] Verify refresh token concurrency and reuse detection
- [x] Verify session revocation after password changes and resets
- [x] Apply a consistent 404 to missing and inaccessible links
- [x] Review CSRF, CORS, and cookie configuration
- [x] Add scheduled cleanup that retains unexpired refresh reuse evidence
- [x] Run the security integration suite
- [x] Review, commit, and push with approval

Maven passed six HTTP security integration tests and the application context test on disposable PostgreSQL.
The account-management regression run also passed 42 HTTP checks and eight Postman assertions.

## Google OpenID Connect

- [x] Optional Google OAuth2 client and configuration
- [x] OAuth account entity and Flyway migration
- [x] Google authentication service
- [x] OAuth success and failure handlers
- [x] Explicit linking for existing password accounts
- [x] LinkSnap JWT and refresh session integration
- [x] Verify the automated integration tests on disposable PostgreSQL
- [ ] Verify Google sign-in manually with configured credentials
- [ ] Review, commit, and push with approval

A clean Maven build passed all 13 tests. The OIDC suite used a local mock provider and
verified both a fresh PostgreSQL schema and an upgrade from V4 to V5.

## Phase 8 backend optimization

- [x] Consolidate redirect writes and make click counting atomic
- [x] Handle alias conflicts without leaving incomplete links
- [x] Validate destinations and expiry, fix generated URLs, and cascade click deletion
- [x] Add bounded link and click-history pagination with DTO projections
- [x] Add V6 owner and click-history indexes and measure query plans
- [x] Add profile-specific configuration, health checks, and basic public rate limits
- [x] Verify the complete Maven suite and packaged production profile
- [ ] Verify staging migration, live Google and SMTP, and frontend pagination
- [ ] Review, commit, and push with approval

Maven verify passed 18 tests and built the production JAR. The JAR passed production-profile smoke checks on disposable PostgreSQL. A populated V5 fixture also upgraded to V6, including a legacy foreign-key name, click-count reconciliation, and cascading deletion.

## Phase 9 Docker and Docker Compose

- [x] Build the Java 21 runtime image from Maven sources and run as a non-root user
- [x] Define backend and PostgreSQL services with health checks and persistent storage
- [x] Document runtime secrets, local Docker setup, and standalone Render configuration
- [x] Verify the full Maven suite on disposable PostgreSQL
- [x] Verify the isolated Docker stack and standalone production container
- [ ] Review, commit, and push with approval

Maven verify passed all 18 tests. The Java 21 backend image measured 540 MB locally and ran as UID 10001. Both Compose services became healthy, and Flyway applied V1 through V6. Login, refresh rotation, URL creation, and redirects passed. The database retained the user, link, and click count after both containers were recreated. Standalone production readiness on port 10000, Secure cookies, and graceful shutdown passed on the isolated test stack.

## Phase 10 Render deployment preparation

- [x] Add a free Docker web-service Blueprint with externally supplied PostgreSQL
- [x] Add Brevo HTTP email delivery while retaining local SMTP
- [x] Document environment settings, database choice, and the Render deployment steps
- [x] Verify Maven, the Docker image and Compose stack, and the Blueprint
- [ ] Review, commit, and push with approval
- [ ] Deploy on Render and verify the live Google, email, and browser flows

All 20 Maven tests passed, including mocked Brevo success and rejection. The official Render schema accepted the Blueprint. Local Compose reached health UP with Flyway V1–V6, and the production profile with Brevo enabled reached UP under a 512 MiB local container limit (302.1 MiB sampled).

Production is configured for Neon’s direct JDBC endpoint. The Render Blueprint retains external datasource variables and creates only the web service. All 20 Maven tests passed again. The production profile reached readiness using `sslmode=require` on disposable PostgreSQL, and Hikari reported a maximum of five connections, zero minimum idle, and a 30-second acquisition timeout. The live Neon connection remains to be verified after configuration in Render.

## Backend cold start

- [x] Enable Spring Boot lazy initialization
- [x] Expose anonymous `GET /api/health` with a plain `UP` response
- [x] Run all 20 Maven tests on isolated PostgreSQL, including the anonymous health check
- [x] Verify the first login on a fresh production-profile process with isolated PostgreSQL

The packaged backend applied Flyway migrations through V6. Its first login returned a JWT and a secure refresh cookie, and `/actuator/health/readiness` returned `UP`.

## Google OAuth callback reliability

- [x] Check the public Render redirect URI, PKCE challenge method, and OAuth session cookie attributes
- [x] Use Google's current token endpoint and read identity from the validated ID token
- [x] Log safe callback failure codes for production troubleshooting
- [x] Run all 21 Maven tests on isolated PostgreSQL, including seven Google OAuth integration tests
- [ ] Deploy with approval and verify Google sign-in on Render
