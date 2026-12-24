# Tomato Live
### Order Dispatch and Real-Time Tracking Backend

A Spring Boot backend for food delivery operations, designed around order lifecycle management, rider dispatch, payment webhook processing, and live delivery tracking.

## Project Overview

Tomato Live provides REST APIs for managing food delivery orders and coordinating riders. It includes JWT-based authentication, role-based authorization, order state management, rider offers, payment webhook verification, and customer support endpoints.

## Technology Stack

- Java 27
- Spring Boot 4
- Spring Security and JWT
- Spring Data JPA / Hibernate
- PostgreSQL
- Server-Sent Events (SSE) for live tracking
- Maven
- OpenAPI / Swagger documentation

## Core Features

- JWT authentication and role-based access.
- Customer order creation with idempotency keys.
- Order lifecycle and status transition validation.
- Rider location updates and availability tracking.
- Nearest-rider selection and rider offers.
- Offer expiry and retry processing.
- Payment webhook signature verification.
- Database-backed customer support responses.
- Real-time order tracking using SSE.
- Evaluation actor generation endpoint.
- Consistent API error responses.

## User Roles

| Role | Access |
|---|---|
| CUSTOMER | Create and view own orders; customer support |
| RESTAURANT | Restaurant-related order operations |
| RIDER | Update own location and manage rider offers |
| ADMIN | Administrative access |

## API Endpoints

| Method | Endpoint | Purpose |
|---|---|---|
| POST | `/api/auth/register` | Register user |
| POST | `/api/auth/login` | Authenticate user |
| POST | `/api/orders` | Create order |
| GET | `/api/orders` | Get customer orders |
| GET | `/api/orders/{id}` | Get order details |
| POST | `/api/orders/{id}/status` | Update order status |
| POST | `/api/riders` | Create rider profile |
| POST | `/api/riders/{id}/location` | Update rider location |
| GET | `/api/riders/{id}/offers` | Get pending rider offers |
| POST | `/api/riders/{id}/offers/{offerId}/accept` | Accept rider offer |
| GET | `/api/orders/{id}/track` | Subscribe to live tracking |
| POST | `/api/payments/webhook` | Process payment webhook |
| POST | `/api/support/ask` | Ask order-related support questions |
| POST | `/api/eval/actors` | Generate evaluation actors |

## Order Lifecycle

The supported order status flow is:

`PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED`

Cancellation is supported for eligible non-terminal orders.

Order creation requires an `Idempotency-Key` header to prevent duplicate requests.

## Authentication

Protected endpoints require a JWT access token:

`Authorization: Bearer YOUR_JWT_TOKEN`

Available roles:

- CUSTOMER
- RESTAURANT
- RIDER
- ADMIN

## Payment Webhook

The payment webhook verifies an HMAC-SHA256 signature using the configured webhook secret.

Required header format:

`X-Signature: t=<timestamp>,v1=<signature>`

The webhook validates the signature and timestamp, checks the payment amount, and records processed event IDs to support idempotent processing.

## Evaluation Actor Setup

The evaluation endpoint is controlled by:

`EVALUATION_ENABLED=true`

Example request:

```json
{
  "riders": 2,
  "restaurants": 1,
  "customers": 2,
  "near": {
    "lat": 19.076,
    "lng": 72.8777
  },
  "rider_capacity": 2
}
```

Endpoint:

`POST /api/eval/actors`

The response contains generated actor IDs and JWT tokens. Rider actors also include their capacity.

Keep generated tokens private.

## Local Setup

### Prerequisites

- Java 27
- PostgreSQL
- Maven (or the included Maven wrapper)

### 1. Clone the repository

```bash
git clone https://github.com/Monika-200677S/tomato-live.git
cd tomato-live
```

### 2. Create the PostgreSQL database

```sql
CREATE DATABASE tomato_live;
```

### 3. Configure environment variables

Set these variables before starting the application:

- `DB_PASSWORD` — PostgreSQL password
- `JWT_SECRET` — Base64-encoded secret key
- `PAYMENT_WEBHOOK_SECRET` — payment webhook signing secret
- `EVALUATION_ENABLED` — set to `true` when evaluation actors are required

Do not commit passwords, JWT secrets, or webhook secrets to GitHub.

### 4. Run tests

Windows PowerShell:

```powershell
$env:JWT_SECRET = [Convert]::ToBase64String((1..32 | ForEach-Object { Get-Random -Maximum 256 }))
.\mvnw.cmd test
```

### 5. Start the application

```powershell
.\mvnw.cmd spring-boot:run
```

The application runs on:

`http://localhost:8080`

## API Documentation

OpenAPI / Swagger documentation:

`http://localhost:8080/docs`

## Current Engineering Notes

The current implementation uses PostgreSQL-backed rider location records and an in-memory SSE connection registry. Dispatch currently calculates rider distance using geographic distance calculations.

Redis GEO-based location indexing, distributed real-time event delivery, large-scale load simulation, and comprehensive dispatch race-condition integration tests remain areas for further development.

Customer support currently uses database-backed order information and rule-based question classification; it is not yet a full LLM tool-calling integration.

## Security Notes

- Passwords are stored using BCrypt hashing.
- JWT authentication protects private APIs.
- Role-based authorization restricts endpoint access.
- Payment webhook signatures are verified.
- Customer order access is restricted by ownership.
- Secrets must be configured through environment variables.

## Repository

GitHub: https://github.com/Monika-200677S/tomato-live

---

**Project:** Tomato Live  
**Category:** Backend Engineering  
**Focus:** Order Dispatch, Rider Coordination, Payment Processing and Real-Time Tracking
