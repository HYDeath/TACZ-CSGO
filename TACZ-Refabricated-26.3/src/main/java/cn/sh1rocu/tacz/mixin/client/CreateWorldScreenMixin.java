package cn.sh1rocu.tacz.mixin.client;

import cn.sh1rocu.tacz.api.event.AddPackFindersEvent;
import cn.sh1rocu.tacz.api.mixin.PackRepositoryExtension;
import com.llamalad7.mixinextras.sugar.Local;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.PackRepository;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Environment(EnvType.CLIENT)
@Mixin(CreateWorldScreen.class)
public class CreateWorldScreenMixin {
    /**
     * 26.1.2 中 openFresh(...) 不再直接调用 createDefaultLoadConfig，而是委托给新增的
     * 私有静态方法 openCreateWorldScreen(...)，真正的 createDefaultLoadConfig 调用点/
     * 本地变量 vanillaOnlyPackRepository（类型 PackRepository）都在这个方法体内，
     * 原先按 openFresh 注入会因扫描不到目标方法体内的调用点而 0/1 失败。
     */
    @Inject(method = "openCreateWorldScreen", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/worldselection/CreateWorldScreen;createDefaultLoadConfig(Lnet/minecraft/server/packs/repository/PackRepository;Lnet/minecraft/world/level/WorldDataConfiguration;)Lnet/minecraft/server/WorldLoader$InitConfig;"))
    private static void tacz$addPacks(Minecraft minecraft, Runnable onClose, java.util.function.Function<net.minecraft.server.WorldLoader.DataLoadContext, net.minecraft.world.level.levelgen.WorldGenSettings> worldGenSettingsFunction, net.minecraft.client.gui.screens.worldselection.WorldCreationContextMapper contextMapper, net.minecraft.resources.ResourceKey<net.minecraft.world.level.levelgen.presets.WorldPreset> presetResourceKey, net.minecraft.client.gui.screens.worldselection.CreateWorldCallback createWorldCallback, CallbackInfo ci, @Local PackRepository repository) {
        AddPackFindersEvent event = new AddPackFindersEvent(PackType.SERVER_DATA, ((PackRepositoryExtension) repository)::tacz$addPackFinder, false);
        AddPackFindersEvent.CALLBACK.invoker().onAddPackFinders(event);
    }
}