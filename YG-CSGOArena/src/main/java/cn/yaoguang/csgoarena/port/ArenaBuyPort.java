package cn.yaoguang.csgoarena.port;

import cn.yaoguang.csgoarena.shop.BuyResult;
import org.bukkit.entity.Player;
import java.util.UUID;

public interface ArenaBuyPort {
    BuyResult buy(Player player, String roundId, String itemId, int quantity, UUID requestId);
}
