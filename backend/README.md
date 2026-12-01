# QuickCart Intelligence API

Spring Boot 3.5 / Java 21 REST API using PostgreSQL, Flyway migrations, Spring Security, BCrypt, JWT, Spring Data JPA and authenticated Server-Sent Events.

Configure `DB_PASSWORD` and `JWT_SECRET` before starting. See the project README for the full setup, API endpoints and migration behavior. Legacy orders/products without a known owner are preserved but intentionally hidden from account-scoped queries.

Run from this directory:

```powershell
mvn spring-boot:run
```
