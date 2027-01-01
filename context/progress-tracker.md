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
