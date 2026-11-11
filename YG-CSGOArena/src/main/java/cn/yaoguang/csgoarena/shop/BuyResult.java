package cn.yaoguang.csgoarena.shop;

import java.util.UUID;

public record BuyResult(UUID requestId, boolean success, BuyFailureCode failure,
                        String itemId, int charged, int refunded, int balance) {
    public static BuyResult failure(UUID requestId, BuyFailureCode code, String itemId, int balance) {
        return new BuyResult(requestId, false, code, itemId, 0, 0, balance);
    }
}
