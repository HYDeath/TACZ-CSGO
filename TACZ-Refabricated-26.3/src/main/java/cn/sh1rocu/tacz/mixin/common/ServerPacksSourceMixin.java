package cn.sh1rocu.tacz.mixin.common;

import cn.sh1rocu.tacz.api.event.AddPackFindersEvent;
import cn.sh1rocu.tacz.api.mixin.PackRepositoryExtension;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.validation.DirectoryValidator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.file.Path;

/**
 * 26.1.2 中原先的单参数 createPackRepository(Path) 已被拆分为两个重载：
 * createPackRepository(Path, DirectoryValidator)（客户端临时建世界界面用）与
 * createPackRepository(LevelStorageSource.LevelStorageAccess)（真正的单人本地服/专用服/Folia 等
 * 加载世界时使用，见 net.minecraft.server.Main 与 WorldOpenFlows 的调用点）。
 * 两个重载都注入，确保无论走哪条路径创建出的 PackRepository 都会触发 AddPackFindersEvent，
 * 避免因目标方法找不到导致该类 Mixin 变换整体失败，进而在加入服务器时的
 * ClientboundSelectKnownPacks 处理阶段抛出“网络协议错误”断线。
 */
@Mixin(ServerPacksSource.class)
public class ServerPacksSourceMixin {
    @Inject(method = "createPackRepository(Ljava/nio/file/Path;Lnet/minecraft/world/level/validation/DirectoryValidator;)Lnet/minecraft/server/packs/repository/PackRepository;", at = @At("RETURN"))
    private static void tacz$addPacksFromPath(Path path, DirectoryValidator directoryValidator, CallbackInfoReturnable<PackRepository> cir) {
        AddPackFindersEvent event = new AddPackFindersEvent(PackType.SERVER_DATA, ((PackRepositoryExtension) cir.getReturnValue())::tacz$addPackFinder, false);
        AddPackFindersEvent.CALLBACK.invoker().onAddPackFinders(event);
    }

    @Inject(method = "createPackRepository(Lnet/minecraft/world/level/storage/LevelStorageSource$LevelStorageAccess;)Lnet/minecraft/server/packs/repository/PackRepository;", at = @At("RETURN"))
    private static void tacz$addPacksFromLevelStorage(LevelStorageSource.LevelStorageAccess levelStorageAccess, CallbackInfoReturnable<PackRepository> cir) {
        AddPackFindersEvent event = new AddPackFindersEvent(PackType.SERVER_DATA, ((PackRepositoryExtension) cir.getReturnValue())::tacz$addPackFinder, false);
        AddPackFindersEvent.CALLBACK.invoker().onAddPackFinders(event);
    }
}
