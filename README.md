# QuickCart Intelligence

QuickCart Intelligence is a React + Vite workspace backed by Spring Boot and PostgreSQL. It provides JWT authentication, account-scoped store records, revenue analytics, product inventory and clearly separated demo records.

## Features

- Registration and sign-in with BCrypt-hashed passwords and JWT-protected APIs
- Protected account profile, profile-name update and password-change endpoints
- Per-user ownership for newly created orders and products
- Account-specific demo records with a reset action that never deletes real records
- Revenue, order, customer and product metrics with date filtering
- Orders, products, customer summaries, categories, analytics and CSV reports
- Authenticated account-specific live order events with periodic refresh fallback
- Responsive layout with independently scrollable sidebar and main content
- Empty-account onboarding with first-order, product and demo-data actions

## Requirements

- Java 21 or newer
- Maven 3.9+
- Node.js 20+
- PostgreSQL 14+

## Database and secrets

Create the database if it does not already exist:

```sql
CREATE DATABASE quickcart_db;
```

In PowerShell, configure the database password and a private JWT signing key. Neither secret has a source-code fallback:

```powershell
$env:DB_URL="jdbc:postgresql://localhost:5432/quickcart_db"
$env:DB_USERNAME="postgres"
$env:DB_PASSWORD="<your PostgreSQL password>"
$env:JWT_SECRET="<private random secret of at least 32 bytes>"
```

Flyway creates the initial schema and applies the ownership, demo-data, category and role migrations. Existing databases are baselined without dropping or recreating tables. Existing orders and products that predate account ownership are preserved with a null owner and excluded from account APIs; their owner cannot be inferred safely. Assign those records only after verifying their ownership. The role migration adds a `USER` role to existing accounts (preserving `ADMIN`), adds a `USER` default, and aborts if it encounters unsupported role values; new registrations are also `USER`.

Category write access is reserved for accounts with the `ADMIN` role. Role assignment is not exposed through the application; a trusted database operator can promote a verified account, for example:

```sql
UPDATE app_users SET role = 'ADMIN' WHERE email = LOWER('<verified-account-email>');
```

The backend reads the role from PostgreSQL for each authenticated request, so role changes do not depend on client-controlled data or stale JWT role claims.

## Run the application

Backend, from the `backend` directory:

```powershell
mvn spring-boot:run
```

Health endpoint: `http://localhost:8080/api/health`

Frontend, in a second terminal from the `frontend` directory:

```powershell
npm install
npm run dev
```

Open the Vite URL (normally `http://127.0.0.1:5173`). To use a different backend, set `VITE_API_URL` in `frontend/.env`, for example `VITE_API_URL=http://localhost:8080/api`.

## API summary

| Method | Endpoint | Purpose |
|---|---|---|
| GET | `/api/health` | API process health |
| POST | `/api/auth/register` | Register a user |
| POST | `/api/auth/login` | Authenticate and issue a JWT |
| GET | `/api/auth/me` | Retrieve the authenticated profile |
| PUT | `/api/auth/profile` | Update the authenticated user's name |
| POST | `/api/auth/password` | Verify current password and set a new password |
| GET | `/api/dashboard/overview` | Account-scoped metrics; accepts `demo`, `from` and `to` |
| GET, POST | `/api/orders` | List or create account-owned orders |
| GET | `/api/orders/{id}` | Retrieve one order owned by the authenticated user; accepts `demo` |
| GET, POST | `/api/categories` | List or create categories for the authenticated account |
| POST | `/api/categories/recover` | Recover missing categories from the authenticated account's products/orders, or add starter categories when no source categories exist |
| PUT, DELETE | `/api/categories/{id}` | Rename or delete an account-owned category |
| GET | `/api/customers` | Account-scoped customer summary |
| GET, POST | `/api/customer-profiles` | Source-separated customer profiles; GET accepts `demo=true|false` |
| GET, POST, PUT, DELETE | `/api/products` | Account-scoped product management |
| GET | `/api/imports/templates/{type}` | Download a products, categories, customers or orders CSV template |
| POST | `/api/imports/{type}/preview` | Validate a CSV and report row-level errors without saving |
| POST | `/api/imports/{type}` | Atomically import a previously validated CSV |
| POST, DELETE | `/api/demo-data` | Load or remove only the authenticated user's demo records |
| GET | `/api/live/events` | Authenticated account-scoped SSE stream |

Only registration, login and health are public. Other endpoints require a valid Bearer JWT. Authenticated `USER` and `ADMIN` accounts can read categories; only `ADMIN` accounts can create, rename or delete them. The browser persists the token in local storage to preserve the existing stateless bearer architecture; it is not shown in the UI, and unauthorized/expired sessions are cleared and returned to login. Use HTTPS in production.

Dashboard totals, order history, products and customer profiles are queried from PostgreSQL and scoped to the logged-in user. Real Data is the initial view; `demo=true` selects only demo records and `demo=false` selects real records. Customer profiles carry the same `demo_data` classification, and profile order totals use only orders from the selected source. Manually created and CSV-imported profiles default to real data. The order list and order-details endpoints default to demo records for API compatibility; pass `demo=false` to retrieve real orders. Demo orders/products carry a `demo_data` marker, are labelled in the UI and can be reset independently. The date range applies to order-based dashboard aggregates; customer-profile totals are account-wide for the selected source.

The dashboard distinguishes customer profiles (including profiles with no orders) from unique buyers in the selected order source/date range. Average order value divides eligible revenue by the number of eligible orders. Category count is account-wide because categories are shared taxonomy records, not demo/real transactions.

Categories are stored per account and are backfilled from existing product and order records. Product and order creation requires a category owned by the authenticated account. Renaming a category updates its account's product and order records so revenue remains associated with the renamed category; deletion is rejected while products or historical orders still reference it. Bulk category imports follow the same ADMIN-only write policy as category creation.

Bulk imports are available from Reports for products, categories, customers and orders. Customer CSVs use `name,email,address`; name is required and email/address are optional. Customer imports create real profiles only and never create orders. Product and order category values must already exist for the authenticated account. Product SKUs, customer names and category names are checked against that account and the uploaded file. Orders have no stable external identifier, so duplicate detection flags exact duplicates within a single uploaded file only. Imports accept up to 10,000 rows and 5 MB, validate every row before writing, and save all rows in one transaction or none. Invalid rows can be downloaded as an error report. Imports create real records and do not alter demo data; imported orders use the existing `COMPLETED` default status. No schema migration is required. Category recovery is authenticated and owner-scoped; it adds missing names from that account's existing products/orders and offers the standard starter categories only when no source categories exist. It never changes products/orders or assigns legacy unowned records. Payment processing, shipping integrations and password reset are not implemented. Arbitrary category role assignment remains ADMIN-only. Logout clears the browser's JWT; stateless tokens are not revoked server-side.

## Checks

```powershell
# frontend
npm run build

# backend
mvn test
```

## Original Business Intelligence Project

QuickCart originally started as an e-commerce Business Intelligence case study associated with my IBM-related internship learning experience.

The original project explored:
- Sales and revenue performance
- Product category analysis
- Customer ratings and returns
- Delivery performance
- Payment behaviour
- Interactive dashboards and analytical reporting

### Original Tools & Technologies

HTML5, CSS3, JavaScript, Chart.js and IBM Cognos Analytics (internship learning).

The original dashboard used demonstration records, not verified company transactions.

## Current Project

The current version is a full-stack rebuild using React, Spring Boot and PostgreSQL, with JWT authentication, account-scoped data and ADMIN/USER role-based category permissions.

## Customer and order management

- Customer profiles can be created, edited, searched and deleted through the authenticated customer API. Customers with order history are protected from deletion.
- Orders support PENDING, PROCESSING, COMPLETED, CANCELLED and REFUNDED statuses.
- Revenue excludes CANCELLED and REFUNDED orders and is included in dashboard and category analytics.
- The legacy three-column order CSV remains supported. An optional fourth `status` column may be supplied with one of the supported status values.

