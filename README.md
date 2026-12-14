<h1 align="center">AIShop</h1>

AIShop is a full-stack electronics web shop (laptops, phones, headphones, keyboards and mice) with a built-in **AI shopping assistant**. Customers can talk to the assistant in Bosnian, and it answers from the live catalog, cart and order data. It can also plan a purchase within a budget and prepare cart changes, which the customer confirms with one click.

The assistant never touches the database directly. Every piece of shop data it sees, and every cart change it prepares, goes through a **Model Context Protocol (MCP) server** exposed by the same backend. The MCP server enforces the user's identity, a per-intent tool allow-list and the rule that the model can only propose cart changes, never perform them.

![AIShop home page](docs/screenshots/aishop1.png)

![Laptop catalog with filters](docs/screenshots/aishop2.png)

![AI assistant planning a purchase within a budget](docs/screenshots/aishop3.png)

---

## Table of contents

- [Features](#features)
- [Tech stack](#tech-stack)
- [Architecture](#architecture)
- [The AI assistant](#the-ai-assistant)
- [The MCP server](#the-mcp-server)
- [Cart proposals and confirmation](#cart-proposals-and-confirmation)
- [Security](#security)
- [Payments](#payments)
- [Data model and migrations](#data-model-and-migrations)
- [Testing](#testing)
- [Running the project](#running-the-project)
- [Team](#team)

---

## Features

**Storefront**
- Product catalog with categories, search, price filters and sorting
- Shopping cart, checkout with shipping details, and order history
- Stripe Checkout payments, with webhook-driven order confirmation, cancellation and refunds
- Account management with JWT access tokens and rotating refresh tokens
- Admin panel for products, categories, orders and users

**AI assistant**
- Natural-language chat in Bosnian with persistent conversations
- Answers about products, prices, availability, categories, the cart and order status, always from live data
- Budget planning, for example: "I have 2000 KM, which is the most expensive laptop I can buy and still afford headphones?"
- Adding, removing and changing cart items as **proposals** that the customer must confirm
- Runs on a local model through **Ollama**, or on any **OpenAI-compatible** API

---

## Tech stack

### Backend

| Area | Technology |
| --- | --- |
| Language and runtime | Java 25 |
| Framework | Spring Boot 4.1 (Web MVC, Data JPA, Validation, Actuator) |
| AI | Spring AI 2.0: `ChatClient`, Ollama and OpenAI model starters |
| MCP | Spring AI MCP server (WebMVC, streamable HTTP) and MCP client, MCP Java SDK |
| Database | Microsoft SQL Server 2022, with Flyway migrations |
| Security | Spring Security, OAuth2 Resource Server (HS256 JWT), BCrypt |
| Payments | Stripe Java SDK (Checkout Sessions, webhooks, refunds) |
| API docs | springdoc-openapi (Swagger UI) |
| Build and quality | Maven, Spotless (google-java-format), JaCoCo |
| Tests | JUnit 5, Mockito, Spring Boot Test, H2 (MSSQL mode), Testcontainers (SQL Server) |

### Frontend

| Area | Technology |
| --- | --- |
| UI | React 19 |
| Build | Vite 8 |
| Styling | Tailwind CSS 4 and hand-written CSS |
| Routing | React Router 7 |
| Server state | TanStack Query 5, Axios |
| Validation | Zod |
| Icons | lucide-react |
| Tests | Node test runner (unit), Vitest, Testing Library and jsdom (UI) |

### Infrastructure

- Docker Compose for SQL Server, Ollama, the backend and seed data
- GitHub Actions CI for the backend (`./mvnw verify`) and the frontend (lint, tests, build)

---

## Architecture

The backend is a single Spring Boot application with two faces:

1. **The REST API** (`/api/**`) used by the React frontend.
2. **The MCP server** (`/mcp`), used only by the backend's own AI chat pipeline. It is closed to the outside world (see [Security](#security)).

When a customer sends a chat message, the backend opens an MCP client session **to itself** over real HTTP, passing along the customer's JWT. The assistant can therefore only see and do what the MCP tools allow for that specific user. This is the same boundary an external AI agent would have to respect.

---

## The AI assistant

### 1. Conversations and idempotency

`AiConversationService` stores conversations and messages in SQL Server (`ai_conversations`, `ai_messages`). Each chat request carries an `X-Chat-Request-ID`:

- If a request with the same ID was already answered, the **saved answer is returned** and the model is not called again.
- An in-flight request is claimed in `ai_chat_requests`. A concurrent duplicate gets `409 Conflict`. A claim that has been stale for more than two minutes can be taken over.
- No transaction or row lock is held while MCP or the model is working. Only the short steps before and after the model call run in transactions.
- If the model fails, the claim is released so the client can retry. If the conversation is deleted while the model is running, any proposal created for that request is revoked.

### 2. Intent routing and tool policy

`AiToolPolicy` classifies every message into an intent and assigns each intent an explicit tool allow-list:

| Intent | Example | Allowed MCP tools |
| --- | --- | --- |
| `CATALOG` | "Imate li laptop do 1500 KM?" | `searchProducts`, `getProductDetails`, `getCategories`, `planPurchaseWithinBudget` |
| `CATEGORIES` | "Koje kategorije imate?" | `getCategories`, `searchProducts` |
| `CART_READ` | "Šta imam u korpi?" | `getMyCart` |
| `ORDERS` | "Koji je status moje narudžbe?" | `getMyOrders` |
| `CART_ADD` | "Dodaj ThinkPad u korpu." | `searchProducts`, `getProductDetails`, `getMyCart`, `addToCart` |
| `CART_REMOVE` | "Izbaci miš iz korpe." | `getMyCart`, `searchProducts`, `getProductDetails`, `removeFromCart` |
| `CART_UPDATE` | "Povećaj količinu na 3." | `getMyCart`, `searchProducts`, `getProductDetails`, `updateCartQuantity` |

The classifier understands negation ("nemoj ništa dodavati u korpu…"), explanations ("kako da…") and follow-up answers. For example, the reply "na 3" to the question "na koliko komada?" continues the earlier cart update. A read-only intent can never reach a cart-changing tool, and if a cart proposal appears during a read-only request, the request fails.

### 3. Deterministic handlers first, language model last

Many questions have exactly one correct answer, so they are answered by code that calls MCP tools directly, without the language model. That makes them fast (milliseconds instead of seconds) and exact. Handlers are tried in order:

| Order | Handler | What it answers |
| --- | --- | --- |
| 10 | `CartAddIntentHandler` | Resolves the product through `searchProducts` and prepares an `addToCart` proposal |
| 20 | `CartModifyIntentHandler` | Finds the cart line through `getMyCart` and prepares a remove or update proposal |
| 30 | `CatalogIntentHandler` | Price filters, cheapest or most expensive per category, product-name price lookups, and budget planning |
| last | `LanguageModelIntentHandler` | Everything else, through Spring AI `ChatClient` with only the allowed tools |

The catalog parser (`CatalogQueryParser`) handles Bosnian phrasing:
- budgets and price ranges ("do 2000 KM", "imam 1500", "od 500 do 1000");
- superlatives ("najjeftiniji", "najskuplji");
- product names in the genitive case ("cijena ThinkPada", "Sonyja", "Motorole");
- reserve clauses ("…a da mi ostane para za slušalice"), including separate limits per category ("za slušalice mi je budžet 100 KM").

Questions it cannot interpret with certainty are handed to the language model instead of being answered wrongly.

### 4. The language model

`LanguageModelIntentHandler` sends the model:
- a Bosnian system prompt (`AiSystemPrompt`) that explains each tool and when to use it;
- the last six conversation turns;
- the customer's message;
- a final system message that names the only tools allowed for this intent.

Tool calls go through Spring AI's tool-calling loop to the MCP tools. If the model or a tool fails, the customer gets a safe message, and that message states that the cart was not changed.

### 5. Reply guard

Before a reply reaches the customer, `CustomerReplyGuard`:
- replaces raw JSON, code blocks, internal tool names and other leaked internals with a neutral message;
- strips internal identifiers (`productId`, `categoryId`, "ID: 42");
- removes Markdown emphasis and headings, because the chat renders plain text;
- replaces any claim that the cart was already changed, when no real proposal exists.

### Example: budget planning

> **Customer:** Imam 2000KM i želim kupiti laptop i slušalice. Za slušalice mi je budžet 100KM. Koji najskuplji laptop i slušalice mogu kupiti sa ovim budžetom?
>
> **Assistant:** S budžetom od 2.000,00 KM najskuplji laptop koji možete kupiti, a da vam ostane za slušalice, je Dell Latitude 5440 po cijeni od 1.899,00 KM.
> Najbolje slušalice do 100,00 KM koje vam staju u ostatak budžeta su … (99,00 KM).
> Ukupno: 1.998,00 KM, a ostaje vam 2,00 KM.

The parser extracts the total budget, the main category, the reserved category and its limit. The numbers come from one call to the `planPurchaseWithinBudget` MCP tool over live prices, not from the model's arithmetic.

---

## The MCP server

The backend exposes its shop capabilities as MCP tools, using Spring AI's annotation scanner (`@McpTool`) over the **streamable HTTP** transport at `/mcp`.

### Tools

| Tool | Class | Purpose | Changes data? |
| --- | --- | --- | --- |
| `searchProducts` | `ProductMcpTools` | Keyword, price range, category and stock filters; sorting and limit | No |
| `getProductDetails` | `ProductMcpTools` | Full details of one product | No |
| `getCategories` | `CategoryMcpTools` | All categories | No |
| `planPurchaseWithinBudget` | `BudgetMcpTools` | Chooses a main product within a total budget while keeping money for other product types, with optional limits per type | No |
| `getMyCart` | `CartMcpTools` | The current user's cart | No |
| `getMyOrders` | `OrderMcpTools` | Order number, status and total only | No |
| `addToCart` | `CartActionMcpTools` | Creates an **add** proposal | Proposal only |
| `removeFromCart` | `CartActionMcpTools` | Creates a **remove** proposal | Proposal only |
| `updateCartQuantity` | `CartActionMcpTools` | Creates a **quantity change** proposal | Proposal only |

### How a tool knows who the user is

The model never supplies a user ID. `McpTransportConfig` decodes the customer's JWT from the MCP request and puts the user ID and the chat request ID into the MCP **transport context**. Tools such as `getMyCart` and `addToCart` read the user from there, so the model cannot ask for another customer's cart or orders.

### Design rules for tools

- **Read-only tools are annotated** (`readOnlyHint`, `idempotentHint`), so any MCP client knows they are safe to call.
- **Minimal data exposure.** `getMyOrders` returns only the order number, status and total. Delivery address, e-mail and phone number never reach the model's context, and a test asserts this.
- **Arithmetic happens in the tool, not in the model.** `planPurchaseWithinBudget` returns the chosen products, the total and the remainder, and its description tells the model to report those numbers instead of computing them.
- **Strict input validation.** Negative prices, invalid IDs, unknown preferences and out-of-range limits are rejected. The JSON schema is generated from the Java signature, including optional nested fields.
- **The cart-changing tools create proposals.** They never call the cart service's mutating methods themselves.

### Budget planning tool

`planPurchaseWithinBudget(budget, mainCategoryId, reserved[{categoryId, maxPrice?}], preference, reservedPreference, limit)`:

1. Sets aside the **cheapest available** product of each reserved category, respecting its optional `maxPrice`.
2. Searches the main category up to `budget − reserved total`, returning the most expensive or the cheapest products first.
3. If the customer wants the best option, spends what is left on the **most expensive reserved products that still fit**.
4. Returns a status (`OK`, `BUDGET_TOO_LOW`, `RESERVED_UNAVAILABLE`, `NO_MAIN_PRODUCT`), the products, the total and the remainder.

---

## Cart proposals and confirmation

The assistant can prepare a cart change, but only the customer can apply it.

- Proposals are stored in SQL Server (`ai_cart_proposals`), so they survive a backend restart.
- `POST /api/ai/cart-actions/{actionId}/confirm` locks the proposal row, applies the cart change and records the outcome **in one transaction**.
- A **repeated or concurrent confirmation** returns the recorded outcome and the current cart, and never adds the item a second time. An integration test sends six concurrent confirmations and checks that the item is added once.
- If the cart change fails, everything is rolled back, the proposal is marked `FAILED` in a separate transaction, and later confirmations return `409`, so a failed change is never retried silently.
- Expired proposals return `410 Gone`. Revoked or foreign proposals return `404`.

---

## Security

- **Authentication.** Stateless JWT access tokens (HS256, 15 minutes) plus refresh tokens that rotate on every use and are stored only as hashes. Passwords are hashed with BCrypt.
- **Authorization.** `USER` and `ADMIN` roles. Catalog writes, all-orders views, order status changes, refunds and the user list are admin-only.
- **Closed MCP endpoint.** `/mcp` requires both the internal `X-Internal-MCP-Token` header, compared in constant time and randomly generated when not configured, and a valid user JWT. External callers get `403`.
- **Rate limiting.** Per-IP limit on login and a per-user token bucket for chat. The chat budget is shared across all conversations and both chat endpoints.
- **Least privilege for the model.** Per-intent tool allow-lists, no user IDs from the model, proposal-only cart tools and minimal order data.
- **Error handling.** RFC 9457 Problem Details responses. In production, error messages and stack traces are hidden.
- **Secrets.** All secrets come from environment variables. None are committed.

---

## Payments

1. The customer places an order from the cart, with shipping details.
2. `POST /api/checkout/create-session` creates a **Stripe Checkout Session** for that order.
3. Stripe calls `POST /api/checkout/webhook`. The signature is verified, and `checkout.session.completed` or `async_payment_succeeded` confirms the order.
4. Customers can cancel unpaid orders. Admins can refund paid orders, and refund status changes are tracked from Stripe events.

---

## Data model and migrations

The schema is versioned with **Flyway** (`backend/src/main/resources/db/migration`). In production, Hibernate only validates it (`ddl-auto=validate`).

| Migration | Content |
| --- | --- |
| V1–V7 | Categories, products, users, refresh tokens, shopping cart, orders, required catalog categories |
| V8 | AI conversations and messages, with a unique request key per conversation |
| V9–V12 | Order payments, payment recovery and refunds, shipping details, confirming paid orders |
| V13 | AI cart proposals (`ai_cart_proposals`) and in-flight chat request claims (`ai_chat_requests`) |

---

## Testing

```bash
cd backend && ./mvnw verify
cd frontend && npm test
```

`./mvnw verify` runs Spotless, all tests and JaCoCo coverage. `npm test` runs the Node unit tests and the Vitest UI tests.

| Level | What it covers |
| --- | --- |
| Unit and slice tests | Intent routing, tool policy, catalog parser, reply guard, rate limiting, security rules, Stripe flows, proposal state machine on a real JPA repository, conversation transactions and idempotency. |
| Query-count tests | Order queries run as a single SQL statement, with no N+1 queries. |
| **Integration test** (`AiCartFlowIntegrationTests`) | **Real SQL Server in Testcontainers, every Flyway migration, the real `/mcp` HTTP transport** and a simulated model. It covers: search, proposal, confirmation, repeated and concurrent confirmation, budget planning, and an `getMyOrders` call over MCP that must not leak personal data. Skipped automatically when Docker is unavailable. |
| **Real-model evaluation** (`AiRealModelEvalTests`) | Bosnian prompts against a real Ollama model, reporting the pass rate per scenario and p50/p95 latency to `target/ai-eval/real-model-eval.json`. It fails if any run changes the cart without confirmation or leaks personal data. |
| Frontend | Unit tests for API contracts, conversations, chat widget, navigation and catalog utilities; UI tests for authentication, shopping flow and the hero slider. |

The real-model evaluation is opt-in, because it needs Docker and a running Ollama:

```bash
cd backend
OLLAMA_MODEL=qwen3.5:4b ./mvnw test -Dtest=AiRealModelEvalTests -Dtest.excludedGroups=none \
  -Deval.runs=3 -Deval.only=pretraga_kataloga,budzet_s_rezervom
```

---

## Running the project

### Option A: Docker Compose (backend, database, model)

Create a `.env` file in the project root:

```env
DB_PASSWORD=YourStrong!Passw0rd
JWT_SECRET=<base64 value of at least 32 random bytes, e.g. `openssl rand -base64 32`>
OLLAMA_MODEL=qwen3.5:4b
```

Then start everything:

```bash
docker compose up --build
```

Compose starts SQL Server, creates the `AIShop` database, pulls the Ollama model, starts the backend on `http://localhost:8081` (Flyway migrates the schema on startup) and loads the demo products.

Then start the frontend:

```bash
cd frontend
npm install
VITE_DATA_SOURCE=api npm run dev
```

Open `http://localhost:5173`. The Vite dev server proxies `/api` to the backend.

### Option B: run the backend locally

Requirements: Java 25, a SQL Server instance with an `AIShop` database, and Ollama with a pulled model.

```bash
cd backend
export DB_USERNAME=sa DB_PASSWORD='YourStrong!Passw0rd' \
       JWT_SECRET="$(openssl rand -base64 32)" OLLAMA_MODEL=qwen3.5:4b
./mvnw spring-boot:run
```

To use OpenAI instead of Ollama, set `AI_PROVIDER=openai` and `OPENAI_API_KEY`. For payments, set `STRIPE_API_KEY` and `STRIPE_WEBHOOK_SECRET`.

Swagger UI is available at `http://localhost:8081/swagger-ui.html`.

### Frontend demo mode

The frontend starts in **mock mode** by default (`VITE_DATA_SOURCE=mock`). The whole storefront then runs in the browser with demo data, and no backend is needed. Set `VITE_DATA_SOURCE=api` to use the real backend.

---

## Team

This project was built together with my colleagues **Fatmir Kurtiši** and **Dino Matković**.
