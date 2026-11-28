# CommerceCore demo walkthrough

Allow about four minutes after the API is ready. Open the [health endpoint](https://commercecore-api-j68a.onrender.com/api/actuator/health) before the session and wait for `UP`. The backend serves under `/api`, so HTTP 404 at its root is expected. Cold starts can take approximately 2–3 minutes.

Use the [live storefront](https://commercecore-web.onrender.com) for public browsing. Prepare a disposable local stack with sample products, fixture addresses, an authorized verified local customer, and a separate owner-controlled local administrator. Keep credential entry and account details off screen. Run all authenticated examples against the local stack. If it is unavailable, narrate the flow from the architecture diagrams or show previously captured, sanitized local screenshots.

| Time | What to show | What to explain |
| --- | --- | --- |
| 0:00–0:40 | Open the live storefront, search or filter the catalog, and open a product. | The static React bundle loads from Render and the browser fetches catalog data from the API. |
| 0:40–1:20 | Switch to the local customer session after sign-in. Add a product to the cart and add or remove it from the wishlist. | The backend authenticates the account and scopes cart and wishlist operations to it. Stock is reserved at checkout. |
| 1:20–2:10 | Select a fixture address on local checkout and place a simulated COD order. Open order history and the new pending order. | The server checks ownership, computes totals and persists order lines, stock changes, simulated payment and cart clearing in one transaction. The stock update succeeds only when enough units remain. |
| 2:10–2:55 | Cancel the local pending order and open its updated details. | The order row lock serializes cancellation with status changes. The first cancellation restores stock and changes the status. A repeat returns the cancelled order without a second restoration. |
| 2:55–3:30 | Switch to the owner-controlled local admin session. Show catalog management, the orders view and analytics with fixture data. | The admin API requires `ROLE_ADMIN`. Show the dashboard without handing over access. |
| 3:30–4:20 | Show the [deployment diagram](ARCHITECTURE.md#deployment), [CI workflow](../.github/workflows/ci-cd.yml) and [Render Blueprint](../render.yaml). | Neon stores transactional data, Resend handles email, GitHub Actions validates builds and tests, and Render deployment is managed separately. Cover cold starts, sender limits and simulated payments. |

## Technical interview explanation

CommerceCore is a React storefront with a layered Spring Boot API and PostgreSQL. Checkout does a conditional stock decrement for each product, in product-ID order, and commits those writes with the order and simulated COD payment. Cancellation locks the order row before inspecting its state, so repeat requests cannot restore the same stock twice. Spring Security manages BCrypt and JWT authentication and protects admin routes, while service ownership checks protect customer resources. Flyway, Docker, and GitHub Actions make the build and schema setup reproducible for the Render and Neon portfolio deployment.
