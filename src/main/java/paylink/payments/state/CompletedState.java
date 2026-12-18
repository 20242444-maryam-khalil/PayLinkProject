package paylink.payments.state;

public final class CompletedState implements PaymentState {
  @Override
  public PaymentStatus status() {
    return PaymentStatus.COMPLETED;
  }

  @Override
  public void markRefunded(PaymentContext context, String reason) {
    context.transitionTo(PaymentStatus.REFUNDED, reason);
  }
}
