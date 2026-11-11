package cn.yaoguang.taczprotect.payment;

import java.util.UUID;

public interface PaymentGateway {
    String name();
    boolean available();
    PaymentResult charge(UUID player, double amount, String operationKey);
    PaymentResult refund(UUID player, double amount, String operationKey);
    record PaymentResult(boolean success, String message) { }
}
