# PayLink — Phase 1 Software Design Pack (Mermaid Source)

**Architecture Stack:** Java 21 / Spring Boot 3 (Layered Modular Monolith)  
**Database:** PostgreSQL / Relational Schema (11 Tables, `NUMERIC(19,4)` Exact Monetary Precision)  
**Target Directory:** `/docs/design/`

---

## 1. Use-Case Diagram (`/docs/design/use-case-diagram.mmd`)

```mermaid
flowchart LR
    %% Actors
    Customer(["Customer"])
    Agent(["Retail Agent"])
    Support(["Support Employee"])
    Admin(["System Administrator"])
    Biller(["Utility Biller System<br/>(ElectroCo / AquaCo / TopUpNet / NetCo)"])
    Scheduler(["System Scheduler / Timer"])

    subgraph PayLink["PayLink Backend System"]
        %% Accounts & Wallet
        UC1(("UC-1: Register Account<br/>(Basic Tier)"))
        UC2(("UC-2: Upgrade Account<br/>to Verified"))
        UC3(("UC-3: View Wallet Balance<br/>& Ledger History"))
        UC4(("UC-4: Top Up Wallet<br/>(Card / Agent Cash)"))
        UC5(("UC-5: Manage Account<br/>Block / Unblock"))

        %% Biller Catalog & Inquiries
        UC6(("UC-6: Browse Active Billers<br/>& Input Schemas"))
        UC7(("UC-7: Manage Billers<br/>& Services"))
        UC8(("UC-8: Run Bill Inquiry<br/>& Fee Quote"))

        %% Payments & Refunds
        UC9(("UC-9: Pay Bill from Wallet"))
        UC10(("UC-10: Pay Bill on Behalf<br/>of Customer"))
        UC11(("UC-11: Run Fraud &<br/>Velocity Checks"))
        UC12(("UC-12: Handle Async<br/>Biller Callback"))
        UC13(("UC-13: Re-Query Unknown<br/>Payment (1m/5m/15m)"))
        UC14(("UC-14: Release Hold on<br/>Failed Payment"))
        UC15(("UC-15: Request / Approve<br/>Completed Refund"))
        UC16(("UC-16: Search Payment &<br/>Audit History"))

        %% Configuration, Notifications & Reconciliation
        UC17(("UC-17: Configure Fees,<br/>Limits & Promotions"))
        UC18(("UC-18: Send SMS & Push<br/>Notifications"))
        UC19(("UC-19: Run Nightly<br/>Reconciliation"))
        UC20(("UC-20: View Daily<br/>Financial Totals"))
    end

    %% Customer Associations
    Customer --- UC1
    Customer --- UC2
    Customer --- UC3
    Customer --- UC4
    Customer --- UC6
    Customer --- UC8
    Customer --- UC9
    Customer --- UC15

    %% Retail Agent Associations
    Agent --- UC4
    Agent --- UC8
    Agent --- UC10

    %% Support Employee Associations
    Support --- UC2
    Support --- UC5
    Support --- UC15
    Support --- UC16
    Support --- UC19

    %% System Administrator Associations
    Admin --- UC7
    Admin --- UC17
    Admin --- UC20

    %% External System & Scheduler Associations
    UC8 --- Biller
    UC9 --- Biller
    UC10 --- Biller
    Biller --- UC12
    Scheduler --- UC13
    UC13 --- Biller
    Scheduler --- UC19
    UC19 --- Biller

    %% Include & Extend Relationships
    UC9 -. "<<include>>" .-> UC11
    UC9 -. "<<include>>" .-> UC18
    UC10 -. "<<include>>" .-> UC9
    UC12 -. "<<extend>>" .-> UC14
    UC13 -. "<<extend>>" .-> UC14
    UC19 -. "<<extend>>" .-> UC14
```

---

## 2. Domain Class Diagram (`/docs/design/domain-class-diagram.mmd`)

```mermaid
classDiagram
    direction TB

    %% Enumerations
    class VerificationLevel {
        <<enumeration>>
        BASIC
        VERIFIED
    }

    class PaymentState {
        <<enumeration>>
        INITIATED
        FUNDS_HELD
        SENT_TO_BILLER
        COMPLETED
        FAILED
        UNKNOWN
        REJECTED
        REFUNDED
    }

    class LedgerEntryType {
        <<enumeration>>
        TOP_UP
        HOLD_PLACE
        HOLD_CAPTURE
        HOLD_RELEASE
        FEE_CREDIT
        COMMISSION_CREDIT
        REFUND
    }

    %% Inheritance Hierarchy (Accounts)
    class Account {
        <<abstract>>
        #UUID accountId
        #String fullName
        #String phoneNumber
        #String email
        #boolean blocked
        #LocalDateTime blockedUntil
        #LocalDateTime createdAt
        +isBlocked() boolean
        +block(String reason) void
        +unblock() void
    }

    class Customer {
        -VerificationLevel verificationLevel
        -BigDecimal dailyLimit
        +upgradeToVerified() void
        +getDailyLimit() BigDecimal
    }

    class Agent {
        -String terminalCode
        -String shopName
        -BigDecimal commissionRate
        +calculateCommission(BigDecimal fee) BigDecimal
    }

    Account <|-- Customer : inheritance
    Account <|-- Agent : inheritance

    %% Wallet & Immutable Ledger (Composition)
    class Wallet {
        -UUID walletId
        -UUID accountId
        -BigDecimal availableBalance
        -BigDecimal heldBalance
        -Long version
        +holdFunds(BigDecimal amount, String ref) LedgerEntry
        +captureHold(BigDecimal amount, String ref) LedgerEntry
        +releaseHold(BigDecimal amount, String ref) LedgerEntry
        +creditFunds(BigDecimal amount, LedgerEntryType type, String ref) LedgerEntry
    }

    class LedgerEntry {
        -UUID entryId
        -UUID walletId
        -String paymentReference
        -LedgerEntryType entryType
        -BigDecimal amount
        -BigDecimal availableAfter
        -BigDecimal heldAfter
        -LocalDateTime createdAt
    }

    Account "1" *-- "1" Wallet : composition (owns)
    Wallet "1" *-- "0..*" LedgerEntry : composition (records)

    %% Biller Catalog & Strategy / Adapter Interfaces
    class Biller {
        -UUID billerId
        -String code
        -String name
        -String serviceCategory
        -String protocolType
        -boolean active
        +isActive() boolean
    }

    class BillerService {
        -UUID serviceId
        -UUID billerId
        -String serviceName
        -String requiredFieldsSchema
        -BigDecimal minAmount
        -BigDecimal maxAmount
        -boolean active
        +validateAmount(BigDecimal amount) boolean
    }

    class FeeRule {
        -UUID ruleId
        -String serviceCategory
        -String feeType
        -BigDecimal fixedOrRateValue
        -BigDecimal minFee
        -BigDecimal tierThreshold
        -BigDecimal aboveThresholdFee
        +computeFee(BigDecimal billAmount) BigDecimal
    }

    class Promotion {
        -UUID promoId
        -UUID billerId
        -LocalDateTime startAt
        -LocalDateTime endAt
        -boolean active
        +isApplicable(LocalDateTime now) boolean
    }

    Biller "1" *-- "1..*" BillerService : composition (offers)
    Biller "1" o-- "0..*" Promotion : aggregation

    %% Core Payment Aggregate & State History
    class Payment {
        -UUID paymentId
        -String referenceNumber
        -String idempotencyKey
        -UUID customerId
        -UUID agentId
        -UUID billerId
        -UUID serviceId
        -String subscriberAccountRef
        -BigDecimal billAmount
        -BigDecimal serviceFee
        -BigDecimal totalAmount
        -BigDecimal agentCommission
        -PaymentState state
        -String billerTransactionId
        -String failureReason
        -int retryCount
        -LocalDateTime createdAt
        +transitionTo(PaymentState target, String reason) void
        +canRefund() boolean
    }

    class PaymentStateTransition {
        -UUID transitionId
        -UUID paymentId
        -PaymentState fromState
        -PaymentState toState
        -String triggerEvent
        -LocalDateTime occurredAt
    }

    Customer "1" -- "0..*" Payment : initiates
    Agent "0..1" -- "0..*" Payment : assists
    Biller "1" -- "0..*" Payment : settles
    BillerService "1" -- "0..*" Payment : targets
    Payment "1" *-- "1..*" PaymentStateTransition : composition (tracks)

    %% Notifications, Reconciliation & Audit
    class NotificationLog {
        -UUID notificationId
        -UUID paymentId
        -UUID accountId
        -String channel
        -String recipient
        -String status
        -int attemptCount
        +incrementAttempt() void
    }

    class ReconciliationReport {
        -UUID reportId
        -UUID billerId
        -LocalDate settlementDate
        -int matchedCount
        -int discrepancyCount
        -LocalDateTime generatedAt
    }

    class ReconciliationDiscrepancy {
        -UUID discrepancyId
        -UUID reportId
        -String paymentReference
        -String internalState
        -String billerStatus
        -String resolutionStatus
    }

    class AuditLog {
        -UUID auditId
        -String actorId
        -String actorRole
        -String action
        -String entityType
        -String entityId
        -String details
        -LocalDateTime createdAt
    }

    Payment "1" -- "0..*" NotificationLog : triggers
    Biller "1" -- "0..*" ReconciliationReport : reconciled in
    ReconciliationReport "1" *-- "0..*" ReconciliationDiscrepancy : composition (flags)
```

---

## 3. Sequence Diagram: "Pay a Bill" (`/docs/design/sequence-pay-bill.mmd`)

```mermaid
sequenceDiagram
    autonumber
    actor Customer
    participant API as PaymentController
    participant Orch as PaymentOrchestrator
    participant Fraud as FraudCheckChain
    participant FeeSvc as FeeCalculationService
    participant Wallet as WalletService
    participant Adapter as BillerAdapter (e.g. ElectroCo)
    participant Notify as NotificationService

    %% Step 1 & 2: Bill Inquiry & Fee Quote
    Customer->>API: GET /api/v1/bills/inquiry(billerCode, meterNumber)
    API->>Adapter: inquireBill(meterNumber)
    Adapter-->>API: BillDetails(dueAmount = 350.00 EGP)
    API->>FeeSvc: calculateFee(billerCode, 350.00)
    FeeSvc-->>API: FeeQuote(fee = 2.50 EGP, total = 352.50 EGP)
    API-->>Customer: 200 OK (bill=350.00, fee=2.50, total=352.50)

    %% Step 3: Payment Submission & Idempotency Check
    Customer->>API: POST /api/v1/payments (Idempotency-Key, billerCode, meterNumber, 350.00)
    API->>Orch: processPayment(request, idempotencyKey)
    Orch->>Orch: checkIdempotency(idempotencyKey)

    alt Duplicate Idempotency Key Exists
        Orch-->>API: returnCachedPaymentResult()
        API-->>Customer: 200 OK (Original Payment Response)
    else New Payment Request (State = Initiated)
        %% Step 4: Fraud & Velocity Chain
        Orch->>Fraud: validate(customerId, 350.00)
        Fraud-->>Orch: checksPassed (Account active, within single & daily limits, velocity <= 5/min)

        %% Step 5: Atomic Hold in Wallet
        Orch->>Wallet: holdFunds(walletId, 352.50, paymentRef)
        Wallet-->>Orch: HoldConfirmed (Ledger HOLD_PLACE recorded, State -> FundsHeld)

        %% Step 6: External Biller Dispatch (10s Timeout)
        Orch->>Orch: transitionState(SentToBiller)
        Orch->>Adapter: executePayment(paymentRef, meterNumber, 350.00)

        alt Biller Confirms Within 10s
            Adapter-->>Orch: BillerConfirmed(billerTxId)
            Orch->>Wallet: captureHoldAndCreditFee(walletId, 352.50, 2.50, agentId, paymentRef)
            Wallet-->>Orch: LedgerSettled (HOLD_CAPTURE + FEE_CREDIT + optional COMMISSION_CREDIT)
            Orch->>Orch: transitionState(Completed)
            Orch->>Notify: sendCompletionReceipt(customerId, paymentRef, 352.50)
            Notify-->>Customer: SMS + Push Receipt Sent
            Orch-->>API: PaymentResult(state = Completed)
            API-->>Customer: 200 OK (Payment Completed)
        else Biller Times Out (> 10s)
            Adapter-->>Orch: TimeoutException (> 10s)
            Orch->>Orch: transitionState(Unknown)
            Note over Orch,Wallet: Funds remain in heldBalance; scheduled retry at 1m, 5m, 15m
            Orch->>Notify: sendProcessingNotice(customerId, paymentRef)
            Notify-->>Customer: Push Notice (Payment Processing)
            Orch-->>API: PaymentResult(state = Unknown)
            API-->>Customer: 202 Accepted (Payment Processing)
        end
    end
```

---

## 4. Sequence Diagram: "Refund a Failed Payment" (`/docs/design/sequence-refund-failed-payment.mmd`)

```mermaid
sequenceDiagram
    autonumber
    participant Trigger as BillerAdapter / Callback / ReconJob
    participant Orch as PaymentOrchestrator
    participant StateM as PaymentStateMachine
    participant Wallet as WalletService
    participant Ledger as LedgerRepository
    participant Audit as AuditLogService
    participant Notify as NotificationService
    actor Customer

    %% Step 1: Failure Signal Received
    Trigger->>Orch: handleBillerFailure(paymentRef, failureCode, reason)
    Orch->>Orch: loadPaymentWithLock(paymentRef)

    %% Step 2: Guard Against Unknown / Illegal State
    Orch->>StateM: validateTransition(currentState, FAILED)
    Note over StateM: Allowed ONLY from SentToBiller or Unknown.<br/>Unknown is NEVER auto-refunded without definitive refusal or missing recon entry.
    StateM-->>Orch: transitionValid (SentToBiller | Unknown -> Failed)

    %% Step 3: Record Failed State
    Orch->>Orch: updateState(FAILED, failureReason)

    %% Step 4: Release Held Funds Back to Available Balance
    Orch->>Wallet: releaseHold(walletId, totalAmount, paymentRef)
    Wallet->>Ledger: appendEntry(HOLD_RELEASE, +totalAmount, paymentRef)
    Ledger-->>Wallet: LedgerEntryPersisted
    Wallet->>Wallet: recalculateBalances(heldBalance -= totalAmount, availableBalance += totalAmount)
    Wallet-->>Orch: HoldReleasedConfirmed

    %% Step 5: Transition to Refunded (Terminal) & Audit
    Orch->>StateM: validateTransition(FAILED, REFUNDED)
    StateM-->>Orch: transitionValid (Failed -> Refunded)
    Orch->>Orch: updateState(REFUNDED)
    Orch->>Audit: recordAudit("SYSTEM", "HOLD_RELEASE_REFUND", paymentRef, failureReason)
    Audit-->>Orch: AuditPersisted

    %% Step 6: Notify Customer of Failure & Refund
    Orch->>Notify: sendFailureAndRefundAlert(customerId, paymentRef, totalAmount, failureReason)
    Notify-->>Customer: SMS + Push Notification (Payment Failed, Hold Released)
```

---

## 5. Payment State Diagram (`/docs/design/payment-state-diagram.mmd`)

```mermaid
stateDiagram-v2
    direction TB

    [*] --> Initiated : Customer submits payment request

    Initiated --> FundsHeld : Fraud checks pass AND wallet has enough funds
    Initiated --> Rejected : Fraud check fails OR wallet funds are insufficient

    FundsHeld --> SentToBiller : Request sent to biller

    SentToBiller --> Completed : Biller confirms (within 10s timeout)
    SentToBiller --> Failed : Biller refuses (error code)
    SentToBiller --> Unknown : No answer within 10s timeout (funds stay held)

    Unknown --> Completed : Biller later confirms (callback, retry 1m/5m/15m, or settlement file)
    Unknown --> Failed : Biller later refuses OR reconciliation finds no payment

    Failed --> Refunded : Hold released to wallet

    Completed --> [*]
    Rejected --> [*]
    Refunded --> [*]

    note right of Unknown
        Never refunded automatically.
        Funds remain in heldBalance until
        definitive confirmation or refusal.
    end note
```

---

## 6. Entity-Relationship (ER) Diagram (`/docs/design/er-diagram.mmd`)

```mermaid
erDiagram
    ACCOUNTS ||--|| WALLETS : "owns (1:1)"
    WALLETS ||--o{ LEDGER_ENTRIES : "records (1:N)"
    ACCOUNTS ||--o{ PAYMENTS : "initiates as customer (1:N)"
    ACCOUNTS ||--o{ PAYMENTS : "assists as agent (0..1:N)"
    BILLERS ||--|{ BILLER_SERVICES : "provides (1:N)"
    BILLERS ||--o{ PROMOTIONS : "runs (1:N)"
    BILLERS ||--o{ PAYMENTS : "receives (1:N)"
    BILLER_SERVICES ||--o{ PAYMENTS : "paid via (1:N)"
    PAYMENTS ||--|{ PAYMENT_STATE_TRANSITIONS : "logs (1:N)"
    PAYMENTS ||--o{ NOTIFICATION_LOGS : "dispatches (1:N)"
    BILLERS ||--o{ RECONCILIATION_REPORTS : "reconciled in (1:N)"
    RECONCILIATION_REPORTS ||--o{ RECONCILIATION_DISCREPANCIES : "contains (1:N)"

    ACCOUNTS {
        uuid account_id PK
        varchar account_role "CUSTOMER | AGENT | SUPPORT | ADMIN"
        varchar full_name
        varchar phone_number UK
        varchar email UK
        varchar verification_level "BASIC | VERIFIED"
        numeric daily_limit "NUMERIC(19,4)"
        varchar terminal_code UK "Nullable (Agents)"
        boolean is_blocked
        timestamp blocked_until
        timestamp created_at
    }

    WALLETS {
        uuid wallet_id PK
        uuid account_id FK, UK
        numeric available_balance "NUMERIC(19,4)"
        numeric held_balance "NUMERIC(19,4)"
        bigint version "Optimistic/Pessimistic Lock"
        timestamp updated_at
    }

    LEDGER_ENTRIES {
        uuid entry_id PK
        uuid wallet_id FK
        varchar payment_reference
        varchar entry_type "TOP_UP | HOLD_PLACE | HOLD_CAPTURE | HOLD_RELEASE | FEE_CREDIT | COMMISSION_CREDIT | REFUND"
        numeric amount "NUMERIC(19,4)"
        numeric available_after "NUMERIC(19,4)"
        numeric held_after "NUMERIC(19,4)"
        timestamp created_at
    }

    BILLERS {
        uuid biller_id PK
        varchar biller_code UK "ELECTROCO | AQUACO | TOPUPNET | NETCO"
        varchar name
        varchar service_category "ELECTRICITY | WATER | MOBILE | INTERNET"
        varchar protocol_type "REST_JSON | SOAP_XML | ASYNC_REST | BATCH_CSV"
        boolean is_active
        timestamp created_at
    }

    BILLER_SERVICES {
        uuid service_id PK
        uuid biller_id FK
        varchar service_name
        jsonb required_fields_schema
        numeric min_amount "NUMERIC(19,4)"
        numeric max_amount "NUMERIC(19,4)"
        boolean is_active
    }

    FEE_RULES {
        uuid rule_id PK
        varchar service_category UK
        varchar fee_type "FIXED | PERCENTAGE | TIERED"
        numeric fixed_or_rate_value "NUMERIC(19,4)"
        numeric min_fee "NUMERIC(19,4)"
        numeric tier_threshold "NUMERIC(19,4)"
        numeric above_threshold_fee "NUMERIC(19,4)"
        timestamp updated_at
    }

    PROMOTIONS {
        uuid promo_id PK
        uuid biller_id FK
        timestamp start_at
        timestamp end_at
        boolean is_active
    }

    PAYMENTS {
        uuid payment_id PK
        varchar reference_number UK
        varchar idempotency_key UK
        uuid customer_id FK
        uuid agent_id FK "Nullable"
        uuid biller_id FK
        uuid service_id FK
        varchar subscriber_account_ref "Meter or Phone Number"
        numeric bill_amount "NUMERIC(19,4)"
        numeric service_fee "NUMERIC(19,4)"
        numeric total_amount "NUMERIC(19,4)"
        numeric agent_commission "NUMERIC(19,4)"
        varchar state "INITIATED | FUNDS_HELD | SENT_TO_BILLER | COMPLETED | FAILED | UNKNOWN | REJECTED | REFUNDED"
        varchar biller_transaction_id
        varchar failure_reason
        int retry_count
        timestamp created_at
        timestamp updated_at
    }

    PAYMENT_STATE_TRANSITIONS {
        uuid transition_id PK
        uuid payment_id FK
        varchar from_state
        varchar to_state
        varchar trigger_event
        timestamp occurred_at
    }

    NOTIFICATION_LOGS {
        uuid notification_id PK
        uuid payment_id FK
        uuid account_id FK
        varchar channel "SMS | PUSH | EMAIL"
        varchar recipient
        varchar status "PENDING | SENT | UNDELIVERED"
        int attempt_count
        timestamp last_attempt_at
    }

    RECONCILIATION_REPORTS {
        uuid report_id PK
        uuid biller_id FK
        date settlement_date
        int matched_count
        int discrepancy_count
        timestamp generated_at
    }

    RECONCILIATION_DISCREPANCIES {
        uuid discrepancy_id PK
        uuid report_id FK
        varchar payment_reference
        varchar internal_state
        varchar biller_status
        varchar resolution_status "OPEN | RESOLVED"
    }

    AUDIT_LOGS {
        uuid audit_id PK
        varchar actor_id
        varchar actor_role
        varchar action
        varchar entity_type
        varchar entity_id
        jsonb before_after_state
        varchar reason
        timestamp created_at
    }
```