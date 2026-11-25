# PayLink — Software Requirements Specification (SRS)

**Document Version:** 1.0 (Phase 1 Deliverable)  
**Target System:** PayLink Digital Wallet & Bill-Payment Backend  

---

## 1. Problem Summary

PayLink operates a nationwide bill-payment and digital wallet platform in Egypt, enabling millions of consumers to pay recurring utility obligations—electricity, water, mobile top-ups, and home internet—either directly through a consumer mobile application or through a network of physical retail agents equipped with PayLink terminals. By digitizing bill settlement, PayLink eliminates long physical queues at utility offices for consumers while providing utility companies (billers) with fast, accurate, and reconciled electronic collections.

The core engineering challenge is building a financial-grade backend ledger and payment orchestration engine that guarantees strict monetary correctness under high concurrency and unreliable external networks. PayLink acts as a custodian of customer funds, earns revenue through configurable service fees, and disburses commissions to retail agents. Any double-charge, lost hold, negative balance, or silent discrepancy between PayLink's internal ledger and a biller's settlement records directly threatens customer trust, financial solvency, and regulatory compliance. Therefore, the system must isolate heterogeneous external biller protocols, handle asynchronous callbacks and timeouts safely, enforce fraud and velocity rules, and scale reliably during peak end-of-month billing surges.

---

## 2. Stakeholders

| Stakeholder | Role / Channel | Primary Goals & Concerns |
| :--- | :--- | :--- |
| **End Customers** | Mobile App Users (Basic & Verified) | Pay utility bills quickly without queues; see exact bill amounts and fees upfront; never be double-charged; receive clear receipts or failure explanations. |
| **Retail Agents** | POS / Terminal Operators | Accept cash top-ups and pay bills on behalf of walk-in customers; earn accurate 40% fee commissions credited promptly upon payment completion. |
| **Utility Billers** | External Integrators (ElectroCo, AquaCo, TopUpNet, NetCo) | Receive valid, properly formatted payment requests; avoid duplicate bill settlements; reconcile daily transaction totals via settlement files. |
| **Support Employees** | Internal Operations & Dispute Staff | Search payments by unique reference; inspect full state histories; block or unblock compromised accounts; review reconciliation discrepancies and approve refunds. |
| **System Administrators** | Internal Platform Managers | Onboard or disable billers and services; adjust fee structures, daily limits, and promotional periods at runtime; monitor daily financial totals and failure rates. |
| **Executive Management & Regulators** | Governance & Oversight | Ensure zero double-charges or negative wallet balances; maintain 100% immutable audit trails for every monetary movement; achieve peak-day availability. |

---

## 3. System Modules & Domain Business Rules

### 3.1 Logical Modules

| Module | Core Responsibility |
| :--- | :--- |
| **Accounts and Wallet** | Customers, agents, verification levels (`Basic`, `Verified`), wallets (available & held balances), append-only ledger entries, holds, top-ups, refunds, and audit logs. |
| **Biller Catalog** | Billers, utility services, required input field schemas (e.g., meter number, phone number), min/max payment amounts, and active/disabled status flags. |
| **Payment Processing** | Payment lifecycle state machine, idempotency enforcement, and end-to-end orchestration of the payment workflow. |
| **Biller Integration** | One protocol-specific adapter per biller (`ElectroCo`, `AquaCo`, `TopUpNet`, optional `NetCo`), 10-second timeout enforcement, scheduled retry queries, and async callback handling. |
| **Fees and Commissions** | Fee calculation strategies (fixed, percentage with minimum floor, tiered, active promotion override) and 40% agent commission calculation. |
| **Notifications** | SMS, email, and push notifications with message templates and 3-attempt retry handling. |
| **Fraud Checks** | Chain of validation rules covering single-payment bounds, daily tier limits, velocity blocking, and manual account blocks. |
| **Reconciliation** | Nightly comparison of external biller settlement files against internal payment records and generation of a discrepancy report. |

### 3.2 Business Rules Summary

* **Monetary Precision:** All currency amounts use exact decimal types (`BigDecimal` / `NUMERIC(19,4)`), never floating-point types.
* **Daily Spending Limits:** `5,000.00 EGP` for `Basic` accounts; `30,000.00 EGP` for `Verified` accounts.
* **Single Payment Bounds:** Minimum `5.00 EGP`, maximum `10,000.00 EGP`.
* **Service Fees:**
  * Electricity & Water: Fixed `2.50 EGP`.
  * Mobile Top-Up: `1.5%` of the amount, minimum `1.00 EGP`.
  * Internet: Tiered — `2.00 EGP` up to `200.00 EGP`; `4.00 EGP` above `200.00 EGP`.
  * Promotion Override: `0.00 EGP` fee for one chosen biller within configurable start and end dates.
* **Agent Commission:** `40%` of the service fee, credited to the agent's wallet when the payment completes.
* **Velocity Rule:** More than `5` payments in `60 seconds` from one account blocks the account for `10 minutes`.
* **Biller Timeout & Retries:** `10 seconds` timeout for live billers (transitions to `Unknown`). A payment in `Unknown` is re-queried up to `3 times` (after `1`, `5`, and `15` minutes) before awaiting nightly reconciliation.
* **Notification Retries:** An SMS or email that fails is retried `3 times`, then marked `Undelivered`.

---

## 4. Payment State Machine & Biller Protocols

### 4.1 Allowed State Transitions

Every payment is in exactly one state. `Completed`, `Rejected`, and `Refunded` are final. A payment in `Unknown` is never refunded automatically: money is returned only once the system is certain the biller did not receive the payment.

| From State | Event / Condition | To State |
| :--- | :--- | :--- |
| `Initiated` | Fraud checks pass and wallet has enough available funds | `FundsHeld` |
| `Initiated` | Fraud check fails OR wallet funds are insufficient | `Rejected` *(Final)* |
| `FundsHeld` | Request sent to biller adapter | `SentToBiller` |
| `SentToBiller` | Biller confirms payment within 10s timeout | `Completed` *(Final)* |
| `SentToBiller` | Biller refuses payment (held funds released) | `Failed` |
| `SentToBiller` | No answer within 10s timeout (funds stay held) | `Unknown` |
| `Unknown` | Biller later confirms (callback, retry query, or settlement file) | `Completed` *(Final)* |
| `Unknown` | Biller later refuses OR reconciliation finds no payment (held funds released) | `Failed` |
| `Completed` | Customer requests refund and support employee approves | `Refunded` *(Final)* |

### 4.2 External Biller Protocols

* **ElectroCo (Electricity):** Synchronous REST/JSON over HTTP.
* **AquaCo (Water):** SOAP-style XML over HTTP; slower (`2` to `4` seconds); custom field names and error codes; rejects payments above the bill amount.
* **TopUpNet (Mobile Top-Up):** Asynchronous REST/JSON; replies `"accepted"` first, then invokes PayLink's callback URL minutes later with `"success"` or `"failed"`.
* **NetCo (Internet — Optional):** Daily batch CSV file; no live inquiry; PayLink uploads a file of payments once per day and receives a result file the next morning.

---

## 5. Functional Requirements — Prioritized User Stories (28 Stories)

### FR-1: Customer Registration & Basic Tier Assignment
* **Priority:** `Must` | **Module:** Accounts and Wallet
* **User Story:** As a new customer, I want to register for a PayLink account so that I receive a digital wallet with a Basic verification level.
* **Acceptance Criteria:**
  * **Given** a prospective user submits valid registration details not already registered, **When** the registration request is processed, **Then** a customer account is created with verification level `Basic`, a daily spending limit of `5,000.00 EGP`, and an active wallet initialized at `0.00 EGP` available and `0.00 EGP` held.
  * **Given** a user submits registration details matching an existing account identifier, **When** the registration request is processed, **Then** the system rejects the duplicate registration with a clear conflict error.

### FR-2: Customer Verification Upgrade
* **Priority:** `Should` | **Module:** Accounts and Wallet
* **User Story:** As a Basic customer, I want my account upgraded to Verified status so that my daily payment limit increases to `30,000.00 EGP`.
* **Acceptance Criteria:**
  * **Given** an active customer account currently at `Basic` verification level, **When** the verification upgrade is approved, **Then** the account level changes to `Verified` and the applicable daily payment limit updates immediately from `5,000.00 EGP` to `30,000.00 EGP`.

### FR-3: Wallet Balance & Transaction History Inquiry
* **Priority:** `Must` | **Module:** Accounts and Wallet
* **User Story:** As a customer, I want to view my available balance, held balance, and chronological transaction history so that I can track my funds accurately.
* **Acceptance Criteria:**
  * **Given** a customer wallet has completed top-ups, completed payments, and an active held payment of `352.50 EGP`, **When** the customer queries their wallet summary, **Then** the system displays exact decimal values for `availableBalance`, `heldBalance` (`352.50 EGP`), and a paginated list of historical ledger transactions.

### FR-4: Wallet Top-Up (Card or Agent Cash)
* **Priority:** `Must` | **Module:** Accounts and Wallet
* **User Story:** As a customer, I want to add funds to my wallet using a simulated payment card or cash deposit via an agent so that I have balance available to pay bills.
* **Acceptance Criteria:**
  * **Given** an active customer wallet with `100.00 EGP` available balance, **When** a top-up of `500.00 EGP` via simulated card or verified agent cash deposit succeeds, **Then** the available balance increases to `600.00 EGP` and a top-up transaction receipt is recorded.
  * **Given** a top-up request with a zero or negative amount, **When** the request is submitted, **Then** the system rejects the operation and leaves the wallet balance unchanged.

### FR-5: Double-Entry / Immutable Ledger Accounting
* **Priority:** `Must` | **Module:** Accounts and Wallet
* **User Story:** As a system architect, I want every balance change to append an immutable ledger entry so that wallet balances are auditable and derived strictly from ledger records.
* **Acceptance Criteria:**
  * **Given** any monetary operation (top-up, hold placement, hold capture, hold release, fee credit, commission credit, or refund), **When** the state change commits, **Then** an immutable ledger entry with exact decimal amount, entry type, reference ID, and timestamp is persisted, and the computed sum of ledger entries matches the wallet's current available and held balances.

### FR-6: Admin Biller & Service Management
* **Priority:** `Must` | **Module:** Biller Catalog
* **User Story:** As an administrator, I want to add, edit, and disable billers and utility services so that the catalog stays current without code modifications.
* **Acceptance Criteria:**
  * **Given** an authenticated administrator submits a new biller configuration with required input fields (e.g., meter number) and min/max bounds, **When** the configuration is saved, **Then** the biller becomes available in the catalog.
  * **Given** an active biller is disabled by an administrator, **When** a customer attempts to inquire or pay against that biller, **Then** the system rejects the request indicating the service is unavailable.

### FR-7: Customer Biller Catalog & Input Schema Discovery
* **Priority:** `Must` | **Module:** Biller Catalog
* **User Story:** As a customer, I want to browse active billers and see the specific input fields and limits each requires so that I can submit valid bill inquiries.
* **Acceptance Criteria:**
  * **Given** active billers exist in the catalog (`ElectroCo`, `AquaCo`, `TopUpNet`) alongside a disabled biller, **When** a customer requests the biller list, **Then** only active billers are returned along with their service type, required input field definitions (e.g., `meterNumber`, `phoneNumber`), and allowed payment amount range.

### FR-8: Pre-Payment Bill Inquiry & Fee Quote
* **Priority:** `Must` | **Module:** Payment Processing
* **User Story:** As a customer, I want to query my due bill amount and see the exact service fee and total charge before confirming payment so that there are no hidden costs.
* **Acceptance Criteria:**
  * **Given** Sara enters a valid ElectroCo meter number with a due balance of `350.00 EGP`, **When** she triggers a bill inquiry, **Then** PayLink queries ElectroCo, calculates the `2.50 EGP` electricity fee, and displays bill amount `350.00 EGP`, fee `2.50 EGP`, and total `352.50 EGP`.
  * **Given** a customer queries NetCo (batch-only biller with no live inquiry), **When** the inquiry endpoint is called, **Then** the system informs the customer that live inquiry is unsupported and prompts for manual bill amount entry within configured bounds.

### FR-9: Bill Payment Execution from Wallet
* **Priority:** `Must` | **Module:** Payment Processing
* **User Story:** As a customer, I want to pay a utility bill from my digital wallet so that my obligation is settled electronically.
* **Acceptance Criteria:**
  * **Given** Sara has `500.00 EGP` available balance and confirms a `350.00 EGP` ElectroCo payment (`352.50 EGP` total), **When** ElectroCo confirms settlement within 10 seconds, **Then** the payment transitions to `Completed`, Sara's available balance becomes `147.50 EGP`, held balance is `0.00 EGP`, and PayLink's fee income ledger is credited `2.50 EGP`.

### FR-10: Request Idempotency Protection
* **Priority:** `Must` | **Module:** Payment Processing
* **User Story:** As a customer on an unstable mobile network, I want retried payment requests with the same idempotency key to return the original outcome so that I am never charged twice.
* **Acceptance Criteria:**
  * **Given** a payment request with idempotency key `IDEMP-901` has already been processed (Hard Case #1), **When** the mobile app submits an identical request with `IDEMP-901` a second time, **Then** no new payment or wallet deduction occurs and the exact response of the first request is returned.

### FR-11: Strict Payment State Machine Enforcement
* **Priority:** `Must` | **Module:** Payment Processing
* **User Story:** As an engineering team, we want every payment to obey only the permitted state transitions in Section 4.1 so that invalid operations (such as refunding an `Unknown` payment) are impossible.
* **Acceptance Criteria:**
  * **Given** a payment is currently in state `Unknown`, `Initiated`, or `Failed`, **When** any component attempts an illegal transition (e.g., `Unknown` -> `Refunded` or `Completed` -> `Failed`), **Then** the state machine rejects the transition with a domain state-violation error and preserves the current state.

### FR-12: Atomic Fund Hold, Concurrency Locking & Release on Failure
* **Priority:** `Must` | **Module:** Accounts and Wallet
* **User Story:** As a wallet custodian, I want funds moved to a held balance before calling a biller—and released if the biller refuses—while preventing concurrent overdrafts.
* **Acceptance Criteria:**
  * **Given** AquaCo refuses a `200.00 EGP` payment (`202.50 EGP` total) with an error code (Hard Case #3), **When** the refusal is processed, **Then** the payment transitions to `Failed` and the `202.50 EGP` hold is immediately released back to available balance.
  * **Given** a wallet holds `400.00 EGP` and two concurrent payment requests of `300.00 EGP` each arrive simultaneously (Hard Case #4), **When** both requests execute, **Then** atomic locking allows exactly one payment to hold funds while the second is immediately `Rejected` for insufficient funds, ensuring the balance never drops below `0.00 EGP`.

### FR-13: Timeout Handling & Scheduled Re-Query Retries
* **Priority:** `Must` | **Module:** Biller Integration
* **User Story:** As a customer, I want a payment whose biller does not respond within 10 seconds to be marked `Unknown` with funds safely held while the backend automatically re-queries the biller.
* **Acceptance Criteria:**
  * **Given** ElectroCo takes 12 seconds to respond to a payment dispatch (Hard Case #2), **When** the 10-second timeout elapses, **Then** the payment transitions from `SentToBiller` to `Unknown`, funds remain held, and the customer is notified that processing is in progress.
  * **Given** a payment is in `Unknown` state, **When** the retry scheduler runs, **Then** the system re-queries the biller up to 3 times at 1-minute, 5-minute, and 15-minute intervals, transitioning to `Completed` if confirmed, `Failed` (with hold release) if refused, or holding until nightly reconciliation if still unresolved.

### FR-14: Asynchronous Biller Callback Ingestion & Deduplication
* **Priority:** `Must` | **Module:** Biller Integration
* **User Story:** As the payment platform, I want to process asynchronous webhook callbacks from TopUpNet and ignore duplicate deliveries so that async mobile top-ups settle exactly once.
* **Acceptance Criteria:**
  * **Given** a TopUpNet payment is in `SentToBiller` or `Unknown` awaiting callback, **When** TopUpNet posts a valid `success` callback, **Then** the payment transitions to `Completed`, held funds are captured, and a receipt is sent.
  * **Given** TopUpNet sends the exact same `success` callback a second time (Hard Case #6), **When** the duplicate webhook arrives, **Then** the system logs the duplicate event, performs no duplicate ledger capture or notification, and returns HTTP `200 OK`.

### FR-15: Multi-Protocol Biller Adapter Support
* **Priority:** `Must` | **Module:** Biller Integration
* **User Story:** As an engineering team, we want isolated protocol adapters for ElectroCo (REST/JSON), AquaCo (SOAP/XML), and TopUpNet (Async REST/JSON)—plus optional NetCo (Batch CSV)—so core payment logic remains protocol-agnostic.
* **Acceptance Criteria:**
  * **Given** a customer pays bills across ElectroCo, AquaCo (including 2–4s XML mapping and overpayment rejection), and TopUpNet, **When** each payment executes, **Then** the respective adapter translates canonical domain requests into the biller's native wire format and maps native responses back to canonical domain outcomes without altering core payment orchestration.

### FR-16: Dynamic Fee Calculation & Promotional Overrides
* **Priority:** `Must` | **Module:** Fees and Commissions
* **User Story:** As a product owner, I want service fees calculated accurately across fixed, percentage, tiered, and promotional schedules so PayLink earns expected revenue.
* **Acceptance Criteria:**
  * **Given** standard fee rules are active without promotions, **When** fees are calculated, **Then** electricity/water bills incur `2.50 EGP`; a `50.00 EGP` mobile top-up incurs `1.00 EGP` (minimum floor over `0.75 EGP`); a `200.00 EGP` mobile top-up incurs `3.00 EGP` (`1.5%`); a `200.00 EGP` internet bill incurs `2.00 EGP`; and a `250.00 EGP` internet bill incurs `4.00 EGP`.
  * **Given** an active promotion is configured for ElectroCo between start and end timestamps, **When** a customer pays an ElectroCo bill within that window, **Then** the service fee evaluates to `0.00 EGP`.

### FR-17: Agent-Assisted Bill Payment & Commission Credit
* **Priority:** `Should` | **Module:** Fees and Commissions
* **User Story:** As a retail agent, I want to pay a bill on behalf of a customer through my terminal and earn 40% of the service fee when the payment completes.
* **Acceptance Criteria:**
  * **Given** an authenticated agent initiates a `350.00 EGP` ElectroCo payment (`2.50 EGP` service fee) for a customer, **When** ElectroCo confirms completion, **Then** the agent's wallet is automatically credited `1.00 EGP` (40% of `2.50 EGP`) via a commission ledger entry.
  * **Given** an agent-initiated payment ends in `Failed` or `Rejected`, **When** the final failure state is recorded, **Then** zero commission is credited to the agent.

### FR-18: Single-Transaction & Daily Limit Enforcement
* **Priority:** `Must` | **Module:** Fraud Checks
* **User Story:** As a risk officer, I want payments exceeding single-transaction bounds or the customer's daily tier limit to be rejected upfront with a clear explanation.
* **Acceptance Criteria:**
  * **Given** a payment amount is `4.00 EGP` (below `5.00 EGP` min) or `10,500.00 EGP` (above `10,000.00 EGP` max), **When** the payment is initiated, **Then** it transitions immediately to `Rejected` with a clear limit-violation message.
  * **Given** a `Basic` customer has already completed `4,800.00 EGP` in payments today, **When** they submit a `300.00 EGP` payment, **Then** the daily limit check fails and transitions the payment to `Rejected` without holding funds.

### FR-19: Velocity Fraud Detection & Temporary Account Block
* **Priority:** `Should` | **Module:** Fraud Checks
* **User Story:** As a security system, I want to block an account for 10 minutes if more than 5 payment attempts occur within 60 seconds so automated abuse is halted.
* **Acceptance Criteria:**
  * **Given** an account has submitted 5 payments within the last 60 seconds, **When** a 6th payment request arrives within that 60-second window, **Then** the velocity rule rejects the 6th payment and places a temporary 10-minute block on the account.
  * **Given** the 10-minute block has elapsed, **When** the customer submits a subsequent valid payment, **Then** the velocity check passes.

### FR-20: Support Payment Lookup & Full Lifecycle Audit View
* **Priority:** `Must` | **Module:** Payment Processing
* **User Story:** As a support employee, I want to search any payment by its unique reference ID and inspect its complete state transition timeline and biller responses.
* **Acceptance Criteria:**
  * **Given** a payment exists with reference `PAY-2026-88412`, **When** a support employee queries by `PAY-2026-88412`, **Then** the system returns customer ID, biller details, amounts, current state, timestamps for every state transition, retry attempts, and linked ledger entries.

### FR-21: Manual Account Block & Unblock by Support
* **Priority:** `Should` | **Module:** Accounts and Wallet
* **User Story:** As a support employee, I want to manually block a suspicious account and unblock it after verification so fraudulent activity can be contained.
* **Acceptance Criteria:**
  * **Given** an active customer account is manually blocked by a support employee with a documented reason, **When** that customer attempts to initiate a payment, **Then** the blocked-account fraud check immediately rejects the payment.
  * **Given** a manually blocked account is unblocked by a support employee, **When** the customer initiates a valid payment afterward, **Then** the blocked-account check passes.

### FR-22: Multi-Channel Customer Notifications (SMS & Push)
* **Priority:** `Must` | **Module:** Notifications
* **User Story:** As a customer, I want to receive both an SMS and a push notification whenever my payment completes or fails so I know the exact status of my money.
* **Acceptance Criteria:**
  * **Given** a payment transitions to `Completed`, **When** the completion event is published, **Then** the notification module dispatches an SMS and a push receipt containing the biller name, amount paid, fee, and payment reference.
  * **Given** a payment transitions to `Failed`, **When** the failure event is published, **Then** the notification module dispatches an SMS and push alert stating the failure reason and confirming that held funds were released.

### FR-23: Notification Retry Resilience & Dead-Letter Marking
* **Priority:** `Should` | **Module:** Notifications
* **User Story:** As a platform engineer, I want failed SMS or email deliveries retried up to 3 times without rolling back completed payments, marking persistently failing messages as undelivered.
* **Acceptance Criteria:**
  * **Given** the external SMS gateway is down when a payment completes (Hard Case #5), **When** the notification dispatcher attempts delivery, **Then** the payment remains `Completed`, the SMS is retried 3 times, and upon exhaustion of retries its status is recorded as `Undelivered`.

### FR-24: Runtime Configuration of Fees, Limits & Promotions
* **Priority:** `Should` | **Module:** Fees and Commissions
* **User Story:** As an administrator, I want to update fee schedules, tier spending limits, and active promotion windows without redeploying the application.
* **Acceptance Criteria:**
  * **Given** an administrator updates the electricity fixed fee from `2.50 EGP` to `3.00 EGP` via the admin configuration API, **When** a customer runs a new electricity bill inquiry immediately afterward, **Then** the quote reflects the updated `3.00 EGP` fee without any service restart.

### FR-25: Immutable Audit Log for Money Movements & Admin Actions
* **Priority:** `Must` | **Module:** Accounts and Wallet
* **User Story:** As a compliance auditor, I want every wallet ledger mutation and administrative configuration change written to an append-only audit log recording actor, timestamp, action, and reason.
* **Acceptance Criteria:**
  * **Given** any monetary movement (hold, capture, release, top-up, commission, refund) or administrative action (biller edit, fee update, account block/unblock) executes, **When** the transaction commits, **Then** an immutable audit record capturing `actorId`, `actorRole`, `timestamp`, `entityId`, `before/after state`, and `reason` is stored.

### FR-26: Nightly Biller Settlement Reconciliation & Discrepancy Report
* **Priority:** `Should` | **Module:** Reconciliation
* **User Story:** As an operations analyst, I want PayLink to compare each biller's nightly settlement file against internal payment records and flag mismatches for support review.
* **Acceptance Criteria:**
  * **Given** a nightly settlement file from ElectroCo lists payment `PAY-771` as settled while PayLink records `PAY-771` as `Failed` (Hard Case #7), **When** the reconciliation job processes the file, **Then** `PAY-771` is flagged as a critical state discrepancy in the daily reconciliation report for support investigation.
  * **Given** an `Unknown` payment is absent from the biller's final settlement file, **When** reconciliation completes, **Then** the payment is transitioned to `Failed` and its held funds are released.

### FR-27: Customer Refund Request & Support Approval Workflow
* **Priority:** `Could` | **Module:** Accounts and Wallet
* **User Story:** As a customer, I want to request a refund for a completed payment in exceptional cases so that a support employee can review and approve crediting funds back to my wallet.
* **Acceptance Criteria:**
  * **Given** a payment is in `Completed` state and a customer submits a refund request, **When** a support employee approves the refund, **Then** the payment transitions to `Refunded`, the customer's available wallet balance is credited via a refund ledger entry, and an audit record is logged.

### FR-28: Executive Daily Financial & Operational Summary
* **Priority:** `Could` | **Module:** Payment Processing
* **User Story:** As an administrator, I want to view daily aggregated totals for completed payments, service fees earned, agent commissions paid, and failure counts per biller.
* **Acceptance Criteria:**
  * **Given** transactions have occurred across ElectroCo, AquaCo, and TopUpNet on a given calendar day, **When** an administrator queries the daily summary endpoint for that date, **Then** the system returns exact decimal totals for gross payment volume, fees earned, commissions paid, and failure counts grouped by biller.

---

## 6. Measurable Non-Functional Requirements (NFRs)

| ID | Quality Attribute | Measurable Requirement | Verification & Metric |
| :--- | :--- | :--- | :--- |
| **NFR-1** | **Correctness** | **Zero (0) double charges** and **zero (0) negative wallet balances** across all concurrent payment races, duplicate idempotency submissions, and duplicate biller callbacks. | Automated concurrency stress suite (50+ parallel threads per wallet) & duplicate replay tests asserting `availableBalance >= 0` and exact ledger sum invariants. |
| **NFR-2** | **Performance** | Sustain at least **100 completed bill payments per second (TPS)** continuously for **60 seconds** (6,000 payments) against containerized mock billers with p95 end-to-end processing latency `<= 500 ms` (excluding simulated biller delay). | k6 / JMeter load test report in Docker Compose environment measuring sustained throughput `>= 100 req/s` and `0%` internal 5xx error rate. |
| **NFR-3** | **Resilience** | A complete outage or 100% timeout rate on one biller (e.g., AquaCo) must cause **0% degradation in success rate** for payments routed to healthy billers (e.g., ElectroCo, TopUpNet). | Fault-injection integration test simulating AquaCo connection refusal/timeouts while verifying `>= 99.9%` success on concurrent ElectroCo payments via isolated bulkhead/timeout pools. |
| **NFR-4** | **Modifiability** | Onboarding a new utility biller (Hard Case #8) requires adding **1 adapter class and 1 configuration entry** inside the Biller Integration and Catalog modules, with **0 lines changed** in Payment Processing, Wallet, Fees, or Fraud modules. | Git diff / architectural fitness check (ArchUnit / dependency rules) verifying zero modifications to core domain packages when adding a fourth mock biller. |
| **NFR-5** | **Auditability** | **100% of wallet balance mutations and admin configuration changes** must produce a persisted, immutable audit record containing actor identity, timestamp, entity reference, and reason. | Automated database invariant check comparing total count of ledger & admin mutation events against audit log rows (`ratio = 1.00`). |
| **NFR-6** | **Testability** | Core domain and application business logic must achieve at least **70% line test coverage** enforced automatically on every pull request. | JaCoCo / Coverage.py / Istanbul coverage report generated in GitHub Actions CI failing the build if domain line coverage `< 70.0%`. |

---

## 7. Hard Cases Traceability Matrix

| Case | Scenario Description | Covered By | Required Verification Outcome |
| :--- | :--- | :--- | :--- |
| **#1** | Mobile app retries identical payment request due to slow network | `FR-10`, `NFR-1` | Single payment & single charge; second call returns original response. |
| **#2** | ElectroCo takes 12 seconds to respond (exceeds 10s timeout) | `FR-11`, `FR-13` | Payment enters `Unknown`; funds stay held; customer notified of processing. |
| **#3** | AquaCo refuses payment with SOAP error code | `FR-12`, `FR-15`, `FR-22` | Payment enters `Failed`; hold released immediately; SMS sent with reason. |
| **#4** | Two simultaneous payments from same wallet exceed combined balance | `FR-12`, `NFR-1` | Exactly one holds funds; second is `Rejected`; balance never negative. |
| **#5** | SMS gateway is unavailable when a payment completes | `FR-22`, `FR-23` | Payment remains `Completed`; SMS retries 3 times then marked `Undelivered`. |
| **#6** | TopUpNet delivers duplicate `success` webhook callback | `FR-14`, `NFR-1` | Payment completes once; duplicate callback ignored and logged. |
| **#7** | Nightly settlement file lists a payment PayLink recorded as `Failed` | `FR-26` | Mismatch flagged in daily reconciliation report for support review. |
| **#8** | New utility biller must be integrated into the platform | `FR-6`, `FR-15`, `NFR-4` | Only new adapter and biller config added; existing modules unchanged. |