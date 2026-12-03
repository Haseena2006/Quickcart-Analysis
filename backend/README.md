# QuickCart Intelligence API

Spring Boot 3.5 / Java 21 REST API using PostgreSQL, Flyway migrations, Spring Security, BCrypt, JWT, Spring Data JPA and authenticated Server-Sent Events.

Configure `DB_PASSWORD` and `JWT_SECRET` before starting. See the project README for the full setup, API endpoints and migration behavior. Legacy orders/products without a known owner are preserved but intentionally hidden from account-scoped queries.

Authenticated CSV import endpoints provide templates, non-mutating previews and atomic account-scoped imports for products, categories, customers and orders. Customer imports create real profiles only and never create orders. Category imports and arbitrary category changes require an ADMIN account; the limited category-recovery endpoint is available to authenticated owners and only restores names from their existing records or offers the fixed starter set. No new entities or database migrations are used.

Run from this directory:

```powershell
mvn spring-boot:run
```
