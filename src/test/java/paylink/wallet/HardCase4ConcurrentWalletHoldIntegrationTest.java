package paylink.wallet;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import jakarta.persistence.EntityManager;
import paylink.accounts.entity.AccountEntity;
import paylink.accounts.entity.UserEntity;
import paylink.wallet.entity.WalletEntity;
import paylink.wallet.repository.WalletRepository;
import paylink.wallet.service.WalletHoldAndCommissionService;
import paylink.wallet.service.WalletOperationResult;

@SpringBootTest
@Testcontainers
class HardCase4ConcurrentWalletHoldIntegrationTest {

  private static final String WALLET_CODE = "WAL-4401";
  private static final BigDecimal INITIAL_AVAILABLE = new BigDecimal("100.0000");
  private static final BigDecimal HOLD_REQUEST_AMOUNT = new BigDecimal("70.0000");
  private static final BigDecimal EXPECTED_REMAINING_AVAILABLE = new BigDecimal("30.0000");

  @Container
  static final PostgreSQLContainer<?> POSTGRES =
      new PostgreSQLContainer<>("postgres:16-alpine")
          .withDatabaseName("paylink_test")
          .withUsername("paylink")
          .withPassword("paylink");

  @DynamicPropertySource
  static void configureDatasource(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
  }

  @Autowired private EntityManager entityManager;

  @Autowired private TransactionTemplate transactionTemplate;

  @Autowired private WalletHoldAndCommissionService walletHoldAndCommissionService;

  @Autowired private WalletRepository walletRepository;

  @Test
  @DisplayName(
      "Hard Case #4 (DB Lock): Two concurrent 70.0000 holds on 100.0000 wallet allow exactly one hold and reject the other without negative balance")
  void concurrentHoldsOnInsufficientBalanceAllowOnlyOneHoldUnderDbLock() {
    transactionTemplate.executeWithoutResult(
        status -> {
          UserEntity user = new UserEntity();
          user.setExternalRef("USR-4401");
          user.setFullName("Test User");
          user.setEmail("test-4401@paylink.local");
          user.setStatus("ACTIVE");
          entityManager.persist(user);

          AccountEntity account = new AccountEntity();
          account.setUser(user);
          account.setAccountNumber("ACC-4401");
          account.setAccountType("CONSUMER");
          account.setCurrency("EGP");
          account.setStatus("ACTIVE");
          entityManager.persist(account);

          entityManager.flush();

          WalletEntity wallet = new WalletEntity();
          wallet.setAccount(account);
          wallet.setWalletCode(WALLET_CODE);
          wallet.setCurrency("EGP");
          wallet.setAvailableBalance(INITIAL_AVAILABLE);
          wallet.setPendingBalance(new BigDecimal("0.0000"));
          wallet.setStatus("ACTIVE");
          entityManager.persist(wallet);
        });

    assertTimeoutPreemptively(
        Duration.ofSeconds(15),
        () -> {
          CountDownLatch readyLatch = new CountDownLatch(2);
          CountDownLatch startLatch = new CountDownLatch(1);

          Callable<HoldAttemptOutcome> taskA =
              () -> runHoldAttempt(readyLatch, startLatch, "HOLD-A");
          Callable<HoldAttemptOutcome> taskB =
              () -> runHoldAttempt(readyLatch, startLatch, "HOLD-B");

          ExecutorService executor = Executors.newFixedThreadPool(2);
          try {
            Future<HoldAttemptOutcome> futureA = executor.submit(taskA);
            Future<HoldAttemptOutcome> futureB = executor.submit(taskB);

            assertTrue(readyLatch.await(5, TimeUnit.SECONDS), "Worker threads did not reach ready gate");
            startLatch.countDown();

            HoldAttemptOutcome outcomeA = futureA.get(10, TimeUnit.SECONDS);
            HoldAttemptOutcome outcomeB = futureB.get(10, TimeUnit.SECONDS);

            List<HoldAttemptOutcome> outcomes = List.of(outcomeA, outcomeB);
            long successCount = outcomes.stream().filter(HoldAttemptOutcome::succeeded).count();
            long failureCount = outcomes.stream().filter(o -> !o.succeeded()).count();

            assertEquals(1L, successCount, "Exactly one concurrent hold must succeed");
            assertEquals(1L, failureCount, "Exactly one concurrent hold must fail");

            HoldAttemptOutcome failedOutcome =
                outcomes.stream().filter(o -> !o.succeeded()).findFirst().orElseThrow();
            assertNotNull(failedOutcome.failure());
            assertTrue(
                failedOutcome.failure() instanceof IllegalStateException,
                "Expected IllegalStateException on insufficient funds, got: "
                    + failedOutcome.failure());

            WalletEntity persisted =
                transactionTemplate.execute(
                    status ->
                        walletRepository
                            .findByWalletCodeForUpdate(WALLET_CODE)
                            .orElseThrow());

            BigDecimal nonNegativeFloor = BigDecimal.ZERO;
            assertTrue(
                persisted.getAvailableBalance().compareTo(nonNegativeFloor) >= 0,
                "availableBalance must never be negative");
            assertEquals(
                0,
                EXPECTED_REMAINING_AVAILABLE.compareTo(persisted.getAvailableBalance()),
                "availableBalance should be 30.0000 after single 70.0000 hold");
            assertEquals(
                0,
                HOLD_REQUEST_AMOUNT.compareTo(persisted.getPendingBalance()),
                "pendingBalance should be 70.0000 after single 70.0000 hold");

            BigDecimal totalBalance =
                persisted.getAvailableBalance().add(persisted.getPendingBalance());
            assertEquals(
                0,
                INITIAL_AVAILABLE.compareTo(totalBalance),
                "availableBalance + pendingBalance must remain equal to 100.0000");
            assertFalse(persisted.getAvailableBalance().signum() < 0);
          } finally {
            executor.shutdownNow();
          }
        });
  }

  private HoldAttemptOutcome runHoldAttempt(
      CountDownLatch readyLatch, CountDownLatch startLatch, String holdRef) {
    readyLatch.countDown();
    try {
      if (!startLatch.await(5, TimeUnit.SECONDS)) {
        return HoldAttemptOutcome.failed(
            new TimeoutException("Timed out waiting for concurrent start signal"));
      }
      WalletOperationResult result =
          walletHoldAndCommissionService.holdFunds(WALLET_CODE, HOLD_REQUEST_AMOUNT, holdRef);
      return HoldAttemptOutcome.succeeded(result);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return HoldAttemptOutcome.failed(ex);
    } catch (RuntimeException ex) {
      return HoldAttemptOutcome.failed(ex);
    }
  }

  private record HoldAttemptOutcome(
      boolean succeeded, WalletOperationResult result, Throwable failure) {

    static HoldAttemptOutcome succeeded(WalletOperationResult result) {
      return new HoldAttemptOutcome(true, result, null);
    }

    static HoldAttemptOutcome failed(Throwable failure) {
      return new HoldAttemptOutcome(false, null, failure);
    }
  }
}