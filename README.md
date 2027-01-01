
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

# URLs
FRONTEND_URL=http://localhost:5173
BACKEND_URL=http://localhost:8080
```

---

# 🌐 Production Services

## PostgreSQL — Neon

The production database is hosted on **Neon**, providing:

- Managed PostgreSQL
- Automatic backups
- SSL connections
- Serverless scaling
- High availability

Simply replace the datasource URL with your Neon connection string.

## Email Verification — Brevo

Brevo is used as the SMTP provider to send verification emails.

Benefits:

- Reliable email delivery
- SMTP integration
- Production-ready infrastructure
- Free developer tier

---

# 🐳 Docker

```bash
docker build -t linksnap .
docker run --env-file .env -p 8080:8080 linksnap
```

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
- Set `COOKIE_SECURE=true` on HTTPS deployments. The refresh cookie is HttpOnly, uses SameSite Strict, and is scoped to `/auth`. The CSRF cookie is readable by the client and is scoped to `/`. Credentialed CORS requests are allowed only from `FRONTEND_URL`. SameSite Strict requires the browser frontend and API to be deployed on the same site for cookie-based refresh.
- Expired refresh, reset, and verification tokens are cleaned up at minute 15 of each hour in UTC. Override the schedule with `APP_AUTH_CLEANUP_CRON` or use `-` to disable it. Rotated refresh tokens are retained through the family's fixed expiry, so reuse can still revoke active successors.

Run the security integration suite against a fresh, disposable local PostgreSQL database named `linksnap_test` or `linksnap_test_*`. Set the usual datasource and application variables, then run the following in PowerShell.

```powershell
$env:LINKSNAP_SECURITY_TESTS = 'true'
$env:COOKIE_SECURE = 'true'
$env:APP_AUTH_CLEANUP_CRON = '-'
.\mvnw.cmd test
```

The suite starts the HTTP server on an available port and invokes cleanup directly. Use separate test credentials and dispose of the database when finished. The backend uses synchronous mail delivery, so public email-request latency can differ. Refresh-token reuse revokes the affected refresh family; access tokens already issued to that family expire on their normal schedule unless all account sessions are explicitly revoked.

## URL Management

- POST /url-mapping/shorten
- GET /url-mapping/my-links
- GET /url-mapping/{id}
- PUT /url-mapping/{id}
- DELETE /url-mapping/{id}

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
