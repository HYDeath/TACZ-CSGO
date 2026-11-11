package cn.yaoguang.taczprotect.payment;

import java.util.UUID;

public final class NoopPaymentGateway implements PaymentGateway {
    @Override public String name() { return "None"; }
    @Override public boolean available() { return true; }
    @Override public PaymentResult charge(UUID player, double amount, String operationKey) { return new PaymentResult(true, ""); }
    @Override public PaymentResult refund(UUID player, double amount, String operationKey) { return new PaymentResult(true, ""); }
}
