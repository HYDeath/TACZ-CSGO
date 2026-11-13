package com.tacz.guns.mixin.client;

import net.minecraft.client.resources.language.ClientLanguage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.ArrayList;
import java.util.List;

/**
 * 语言兜底：好几个内置枪包（cs2_wt、cs2guns、zyadd……）只带 {@code zh_cn}。
 * 游戏语言不是中文时，这些枪、刀、配件的名字查不到，物品栏里显示的就是
 * {@code cs2_wt.gun.ak47.name} 这种原始 key。
 *
 * <p>{@code ClientLanguage.loadFrom} 按列表顺序加载、后面的覆盖前面的，原版传进来的是
 * {@code [en_us, 当前语言]}。把 {@code zh_cn} 垫在最前面：别的语言有的词条照常用别的语言，
 * 只有中文才有的词条显示中文，而不是 key。</p>
 */
@Mixin(ClientLanguage.class)
public class LanguageMixin {
    @ModifyVariable(method = "loadFrom", at = @At("HEAD"), argsOnly = true)
    private static List<String> tacz$chineseAsLastResort(List<String> languageStack) {
        if (languageStack.contains("zh_cn")) {
            return languageStack;
        }
        List<String> withFallback = new ArrayList<>(languageStack.size() + 1);
        withFallback.add("zh_cn");
        withFallback.addAll(languageStack);
        return withFallback;
    }
}
