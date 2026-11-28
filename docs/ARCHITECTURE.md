# CommerceCore architecture

CommerceCore is a React single-page application backed by one layered Spring Boot REST application. PostgreSQL stores commerce and account data. The [PostgreSQL migration](../commercecore-backend/src/main/resources/db/postgresql/V1__initial_schema.sql) defines the deployed schema.

## Deployment

```mermaid
flowchart LR
    B["Browser"] -->|"Load SPA assets"| F["Render Static Site"]
    F -.->|"Serves React bundle to browser"| B
    B -->|"HTTPS /api from running React app"| A["Render Docker Web Service · Spring Boot"]
    A -->|"JDBC over TLS"| D["Neon PostgreSQL 16"]
    A -->|"HTTPS email API"| R["Resend"]
```

Render rewrites nested storefront paths to `index.html`. The static site provides the JavaScript bundle and the browser calls the configured API origin directly. The backend uses the `prod` profile and communicates with Neon and Resend. The [Render Blueprint](../render.yaml) configures the backend health probe and disables automatic deploys. The backend root returns HTTP 404 by design. Check `/api/actuator/health` for availability. See the [Render guide](../RENDER_DEPLOYMENT.md) for TLS and environment setup.

## Backend components

```mermaid
flowchart LR
    HTTP["HTTP request"] --> SEC["Spring Security · JWT filter"]
    SEC --> MVC["Spring MVC · auth interceptor · REST controllers"]
    MVC --> SVC["Services · validation and business rules"]
    MVC --> ERR["Exception handler · API error responses"]
    SVC --> REPO["Spring Data JPA repositories"]
    REPO --> DB["PostgreSQL · Flyway schema"]
    SVC --> MAP["DTO mapping"]
    SVC --> MAIL["Async email service"]
    MAIL --> RESEND["Resend adapter in prod"]
    MAIL --> REPO
```

Controllers accept Jakarta-validated DTOs and delegate to application services. Services enforce resource ownership, calculate checkout totals, and own transaction boundaries. Repositories combine JPA queries with targeted stock updates and an order row lock. Mappers keep persistence entities out of API response contracts.

## Frontend

React Router separates public, customer, and administrator views. Redux Toolkit holds auth, cart, and wishlist state. Feature API modules share an Axios client that attaches the bearer access token, coordinates refresh on eligible responses, and retries eligible reads. Client-side route guards support navigation. Spring Security and backend ownership rules enforce access. Vite proxies `/api` locally and uses the build-time API base URL on Render.

## Database relationships

```mermaid
erDiagram
    USERS ||--o{ USER_ROLES : has
    ROLES ||--o{ USER_ROLES : grants
    USERS ||--o{ ADDRESSES : owns
    USERS ||--o| CART : owns
    USERS ||--o| WISHLIST : owns
    USERS ||--o{ ORDERS : places
    USERS ||--o{ REVIEWS : writes
    CATEGORIES |o--o{ CATEGORIES : parents
    CATEGORIES ||--o{ PRODUCTS : contains
    PRODUCTS ||--o{ PRODUCT_IMAGES : has
    PRODUCTS ||--o{ REVIEWS : receives
    CART ||--o{ CART_ITEMS : contains
    WISHLIST ||--o{ WISHLIST_ITEMS : contains
    ORDERS ||--o{ ORDER_ITEMS : contains
    PRODUCTS ||--o{ CART_ITEMS : referenced_by
    PRODUCTS ||--o{ WISHLIST_ITEMS : referenced_by
    PRODUCTS ||--o{ ORDER_ITEMS : referenced_by
    ADDRESSES ||--o{ ORDERS : ships_to
    ADDRESSES ||--o{ ORDERS : bills_to
    ORDERS ||--o| PAYMENTS : records
```

The schema gives users unique emails and allows at most one cart and wishlist per user. The role join table uses a composite primary key. An order references distinct shipping and billing fields, which may point to the same saved address. Order items retain the product name and unit price used at checkout. Email delivery attempts are recorded separately in `email_logs`. See the [field-level ER reference](ER-DIAGRAM.md).

## Authentication and authorization

```mermaid
sequenceDiagram
    actor C as Customer
    participant W as React storefront
    participant A as Spring Security and AuthService
    participant P as PostgreSQL
    C->>W: Enter email and password
    W->>A: POST /api/auth/login
    A->>P: Load normalized email and roles
    A->>A: Check enabled, unlocked, and BCrypt password
    alt Credentials accepted
        A->>P: Save refresh JWT and last-login timestamp
        A-->>W: Access JWT, refresh JWT, and user details
        W->>A: Protected API call with bearer JWT
        A->>P: Load user and current authorities
        A-->>W: Authorized resource or access error
    else Credentials rejected
        A-->>W: Authentication error
    end
    opt Access token needs refresh
        W->>A: POST /api/auth/refresh-token
        A->>P: Match stored refresh JWT and replace it
        A-->>W: Return new token pair
    end
```

Spring Security uses BCrypt cost 12 for password checks. Admin API routes require `ROLE_ADMIN`. Customer data such as orders and addresses is scoped through the authenticated principal and service ownership checks. Refresh checks the stored token, which is cleared on logout or password change or reset. An already-issued bearer access JWT can remain valid until expiry.

### Registration and verification

1. Registration normalizes the email, checks uniqueness, and creates a disabled account with `ROLE_CUSTOMER`, a cart, and a wishlist in a transaction.
2. The service creates a 24-hour verification token and hands email delivery to the async email integration. The frontend link leads to the verification page, which submits the token to the API.
3. Verification checks token expiry, enables the account, and clears the token fields. Password reset uses a separate 30-minute token, replaces the BCrypt hash, and clears reset and refresh state.

## Checkout and inventory

```mermaid
sequenceDiagram
    actor C as Customer
    participant API as Order controller
    participant S as Order service transaction
    participant DB as PostgreSQL
    participant E as Async email service
    C->>API: POST /api/orders/checkout with address IDs and COD
    API->>S: Checkout for authenticated user
    S->>DB: Load cart and addresses, persist order and lines
    S->>DB: Guarded stock updates in ascending product ID order
    alt Every reservation updates one row
        S->>DB: Save pending COD payment and clear cart
        S->>E: Hand off confirmation email
        S->>DB: Commit
        API-->>C: Return order
    else An item cannot be reserved
        S->>DB: Roll back order and earlier reservations
        API-->>C: Return checkout error
    end
```

The service verifies cart contents and address ownership and computes totals on the server. It groups quantities by product ID and reserves each product with a single conditional update that decrements stock and increments units sold only when remaining stock is sufficient. A preliminary read provides early feedback. The conditional update and affected-row check enforce the stock rule under contention. Sorting by product ID provides consistent stock row-lock ordering across multi-item orders. No stock is held by adding an item to the cart.

Checkout persists the order, line items, stock changes, simulated payment, and cart changes in one transaction. An async confirmation can be handed off before commit. Email delivery is outside the database transaction and has no durable transactional outbox.

## Cancellation and order lifecycle

```mermaid
sequenceDiagram
    actor U as Customer or administrator
    participant S as Order service transaction
    participant D as PostgreSQL
    U->>S: Cancel an order
    S->>D: Load order with pessimistic write lock
    S->>S: Check customer ownership or admin transition
    alt Already cancelled
        S-->>U: Return current order
    else Pending or confirmed
        S->>D: Restore stock and adjust units sold in product ID order
        S->>D: Save CANCELLED and update simulated payment
        S->>D: Commit
        S-->>U: Return cancelled order
    else Past the cancellation window
        S-->>U: Reject transition
    end
```

Cancellation and admin status updates serialize on the order row. A repeat cancellation reads the committed `CANCELLED` state and returns without restoring stock again. Stock restoration and the order/payment update commit together. A pending COD payment becomes failed on cancellation. A successful simulated payment becomes refunded without moving money.

```mermaid
stateDiagram-v2
    [*] --> PENDING: COD checkout
    PENDING --> CONFIRMED
    CONFIRMED --> PACKED
    PACKED --> SHIPPED
    SHIPPED --> DELIVERED
    PENDING --> CANCELLED
    CONFIRMED --> CANCELLED
    DELIVERED --> [*]
    CANCELLED --> [*]
```

Admin transitions advance the fulfillment path. The customer or admin can cancel from pending or confirmed. Delivery marks a pending COD payment successful. Repeating the current status returns the current order. Requests that skip allowed states are rejected.

## Errors, rate limits, and security trade-offs

- Bean Validation and service checks reject invalid input and disallowed state changes. The global exception handler translates known errors into HTTP responses and gives unexpected failures a generic message. In production, Swagger is disabled and health omits component details.
- The auth interceptor applies endpoint-specific, in-memory fixed windows keyed by the socket peer and responds with HTTP 429 when capped. A proxy can cause users to share a bucket, and limits reset when the process restarts.
- The frontend stores bearer tokens in browser local storage. This makes reload persistence straightforward and gives scripts running in the same origin access to the tokens. Keep deployment secrets in backend environment variables and restrict CORS to the intended origin.
- Stock protection applies to the guarded checkout path. Cancellation has a replay guard, while checkout itself has no request idempotency key. The React client does not automatically replay order submissions.
- Simulated COD, asynchronous email without an outbox, free-tier quotas and cold starts, and restricted test-sender delivery constrain the hosted demo.

## CI and managed deployment

[GitHub Actions](../.github/workflows/ci-cd.yml) validates the Compose configurations, reviews PR dependencies, runs backend tests with disposable PostgreSQL, builds the JAR, and lints and builds the frontend. Main-branch pushes also build container images without publishing them. Render applies approved releases through its managed deployment path. Flyway applies the PostgreSQL schema on backend startup before Hibernate validation. Legacy MySQL uses separate Compose/profile settings and migration history.
