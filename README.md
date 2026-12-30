# MoneyManager

**A personal finance REST API that turns bank alerts into categorized income and expenses.**

Record transactions by hand or forward INR bank alerts from Android. MoneyManager checks for duplicates, remembers how you categorize each payee, and sends ambiguous alerts to the dashboard for review. You can track your balance, search past transactions, and download an Excel report.

**Java 21 · Spring Boot 3.5.4 · PostgreSQL · Spring Security · JWT · Apache POI**

[Quick start](#quick-start) · [Try the API](#try-the-api) · [Engineering tour](#engineering-tour) · [Android setup](SMS-SETUP.md) · [Tests](#tests)

## From bank alert to expense

Suppose your phone forwards this example message.

> INR 250.00 debited to Test Cafe on 30/12/2026 Ref 987654321001

| What happens | What you see |
| --- | --- |
| The parser identifies the amount, date and debit direction | A ₹250 expense for Test Cafe |
| Your phone forwards the same reference again | Your balance stays unchanged |
| You change the category to Food | Future debits to Test Cafe use Food. Earlier entries keep their categories. |
| A different alert has an unclear amount, date or direction | A pending review appears on the dashboard so you can correct it before saving |

SMS import is optional. The backend accepts plain text at `POST /api/transactions/sms` using an `x-api-key` header and one configured destination profile. It stores unresolved messages in PostgreSQL. Filter out OTPs on the phone before forwarding anything. Follow the [Android setup and test guide](SMS-SETUP.md) to connect a device.

## Quick start

This repository contains the backend. You can try it with curl without running a frontend.

Start with JDK 21, a running PostgreSQL server and a Brevo SMTP account with a verified sender. The Maven wrapper is included. Run the following commands from the repository root in a Bash or Zsh shell.

### 1. Configure the application

Create an empty database with `createdb moneymanager` or use an existing development database. Replace the example credentials below. Keep secrets out of source control.

```bash
export POSTGRE_URL='jdbc:postgresql://localhost:5432/moneymanager'
export POSTGRE_USERNAME='your_database_user'
export POSTGRE_PASSWORD='your_database_password'

export BREVO_PORT=587
export BREVO_USERNAME='your_smtp_login'
export BREVO_PASSWORD='your_smtp_key'
export BREVO_EMAIL='verified-sender@example.com'

export JWT_SECRET_KEY="$(openssl rand -hex 32)"
export BACKEND_URL='http://localhost:8080'
export FRONTEND_URL='http://localhost:5173'
```

The database user needs permission to create and update tables. Hibernate updates the schema on startup. Keep the JWT key stable across restarts to preserve existing sessions. Activation links use the backend URL. Password reset links use the frontend URL.

### 2. Start the server

```bash
./mvnw spring-boot:run
```

In another terminal, check that the API responds.

```bash
API=http://localhost:8080/api/v1.0
curl "$API/health"
# Application is running
```

<details>
<summary>Run with Docker</summary>

Use the same exported variables in the shell where you start Docker. For PostgreSQL running on the host with Docker Desktop, replace `localhost` in `POSTGRE_URL` with `host.docker.internal`.

```bash
docker build -t moneymanager .
docker run --rm -p 8080:9090 -e SERVER_PORT=9090 \
  -e POSTGRE_URL -e POSTGRE_USERNAME -e POSTGRE_PASSWORD \
  -e BREVO_PORT -e BREVO_USERNAME -e BREVO_PASSWORD -e BREVO_EMAIL \
  -e JWT_SECRET_KEY -e BACKEND_URL -e FRONTEND_URL moneymanager
```

</details>

## Try the API

Use the terminal where you set `API`. Replace the example email with an inbox you control and choose a local test password. Open the activation link emailed to you before signing in.

```bash
curl -X POST "$API/register" -H 'Content-Type: application/json' \
  -d '{"fullName":"Alex","email":"alex@example.com","password":"demo-pass-123"}'
```

After activation, sign in and copy the response's `token` value.

```bash
curl -X POST "$API/login" -H 'Content-Type: application/json' \
  -d '{"email":"alex@example.com","password":"demo-pass-123"}'
```

Create a category and use its returned `id` as `CATEGORY_ID` below.

```bash
TOKEN='paste-token-here'
curl "$API/categories" -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"name":"Food","type":"expense","icon":"🍽️"}'
```

```bash
CATEGORY_ID=1
curl "$API/expenses" -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d "{\"name\":\"Test Cafe\",\"amount\":250.00,\"categoryId\":$CATEGORY_ID,\"date\":\"$(date +%F)\"}"

curl "$API/dashboard" -H "Authorization: Bearer $TOKEN"
```

Check `totalExpense` and `recentTransactions` for the new purchase. The dashboard also returns `totalIncome`, `totalBalance` and pending `smsReviews`.

### More authenticated routes

All paths below are relative to `/api/v1.0`.

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/profile` | View the signed-in profile |
| GET, POST | `/incomes`, `/expenses` | List or record transactions |
| PATCH | `/incomes/{id}/category`, `/expenses/{id}/category` | Change a transaction's category |
| PUT, DELETE | `/categories/{id}` | Edit a category or remove an unused one |
| POST | `/filter` | Search by type, date range and keyword with sorting |
| GET | `/excel/download/income`, `/excel/download/expense` | Download an Excel workbook |
| GET | `/email/income-excel`, `/email/expense-excel` | Email a workbook to the account holder |

## Engineering tour

Start in [the Java source tree](src/main/java/com/janmjay/expansetracker). Controllers handle HTTP requests, services enforce business rules, and Spring Data JPA repositories persist entities. DTOs define the data exchanged with clients.

| Design question | Where to look |
| --- | --- |
| How can a password change invalidate an existing JWT? | [JwtAuthenticationFilter](src/main/java/com/janmjay/expansetracker/security/JwtAuthenticationFilter.java) checks the token's session version against the profile through the user details service. |
| What keeps a retried SMS from counting twice? | [SmsController](src/main/java/com/janmjay/expansetracker/sms/SmsController.java) tracks receipts per profile using a bank reference or normalized message text. |
| How does a correction affect future imports? | [SmsCategories](src/main/java/com/janmjay/expansetracker/sms/SmsCategories.java) checks saved payee preferences and previous entries before applying keyword rules. |
| How does the API handle money and ownership? | [ExpenseService](src/main/java/com/janmjay/expansetracker/service/ExpenseService.java) uses `BigDecimal` amounts and checks category ownership and type before saving. |
| What runs in the background? | [NotificationService](src/main/java/com/janmjay/expansetracker/service/NotificationService.java) schedules daily reminders at 10 PM and expense summaries at 10:30 PM IST. |

## Tests

The [test suite](src/test/java/com/janmjay/expansetracker) covers registration, password resets, category ownership, SMS parsing, duplicate delivery and review. Integration tests use H2 in PostgreSQL compatibility mode.

```bash
BREVO_PORT=587 \
  BREVO_EMAIL=test@example.invalid \
  BREVO_USERNAME=test \
  BREVO_PASSWORD=test \
  BACKEND_URL=http://localhost:8080 \
  FRONTEND_URL=http://localhost:5173 \
  JWT_SECRET_KEY=$(openssl rand -hex 32) ./mvnw test
```
