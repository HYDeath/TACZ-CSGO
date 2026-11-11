package cn.sh1rocu.tacz.mixin.client;

import cn.sh1rocu.tacz.api.event.AddPackFindersEvent;
import cn.sh1rocu.tacz.api.event.InputEvent;
import cn.sh1rocu.tacz.api.mixin.PackRepositoryExtension;
import cn.sh1rocu.tacz.util.forge.ClientHooks;
import cn.sh1rocu.tacz.util.ItemNbt;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.input.BombDefuseClient;
import com.tacz.guns.client.util.ProxyGunRebuilder;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.main.GameConfig;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Shadow
    public abstract PackRepository getResourcePackRepository();

    @Shadow
    @Final
    public Options options;

    @Shadow
    @Nullable
    public net.minecraft.client.multiplayer.ClientLevel level;

    @Shadow
    @Nullable
    public MultiPlayerGameMode gameMode;

    @Shadow
    @Nullable
    public LocalPlayer player;

    @Shadow
    private int rightClickDelay;

    @Inject(method = "handleKeybinds", at = @At("HEAD"))
    private void tacz$stealInventoryForC4Defuse(CallbackInfo ci) {
        if (BombDefuseClient.shouldStealInventoryKey((Minecraft) (Object) this)) {
            while (this.options.keyInventory.consumeClick()) {
                // inventory key is hold-to-defuse while standing on a planted C4
            }
        }
        if (this.player != null
                && com.tacz.guns.csgo.client.CsgoNametagHider.blockThirdPerson(this.player.isSpectator())) {
            while (this.options.keyTogglePerspective.consumeClick()) {
                // F5 is consumed before vanilla cycles the camera
            }
            if (!this.options.getCameraType().isFirstPerson()) {
                this.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            }
        }
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void tacz$rebuildProxyGunsEachTick(CallbackInfo ci) {
        com.tacz.guns.client.util.TaczHangWatchdog.beat();
        if (this.player == null) return;
        ProxyGunRebuilder.rebuildPrioritySlots(this.player.getInventory());
        AbstractContainerMenu menu = this.player.containerMenu;
        if (menu != this.tacz$lastMenu) {
            this.tacz$lastMenu = menu;
            this.tacz$fullScanDelay = 0;
        }
        if (this.tacz$fullScanDelay-- > 0) return;
        this.tacz$fullScanDelay = 20;
        ProxyGunRebuilder.rebuildInventory(this.player.getInventory());
        if (menu == null) return;
        for (Slot slot : menu.slots) {
            ItemStack current = slot.getItem();
            ItemStack rebuilt = ProxyGunRebuilder.tryRebuild(current);
            if (rebuilt != current) slot.set(rebuilt);
        }
    }

    @Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/repository/PackRepository;reload()V"))
    private void tacz$addPacks(GameConfig gameConfig, CallbackInfo ci) {
        AddPackFindersEvent event = new AddPackFindersEvent(PackType.CLIENT_RESOURCES, ((PackRepositoryExtension) this.getResourcePackRepository())::tacz$addPackFinder, false);
        AddPackFindersEvent.CALLBACK.invoker().onAddPackFinders(event);
    }

    @Inject(method = "clearClientLevel(Lnet/minecraft/client/gui/screens/Screen;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;resetData()V"))
    private void tacz$disconnect(Screen screen, CallbackInfo ci) {
        ClientHooks.firePlayerLogout(this.gameMode, this.player);
    }

    @Unique
    private int tacz$fullScanDelay;

    @Unique
    private AbstractContainerMenu tacz$lastMenu;

    @Unique
    private InputEvent.InteractionKeyMappingTriggered tacz$onClickInput(int button, KeyMapping keyMapping, InteractionHand hand) {
        InputEvent.InteractionKeyMappingTriggered event = new InputEvent.InteractionKeyMappingTriggered(button, keyMapping, hand);
        InputEvent.InteractionKeyMappingTriggered.EVENT.invoker().onInteractionKeyMappingTriggered(event);
        return event;
    }

    @Unique
    private boolean tacz$holdingWeapon() {
        return this.player != null && IGun.getIGunOrNull(this.player.getMainHandItem()) != null;
    }

    /**
     * Cancel vanilla left-click before it can emit swing / destroy-block
     * packets. The mid-method injects still miss air-look and some 26.1 paths,
     * which is what pushed TACZ players into Paper's packet-rate kick.
     */
    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void tacz$cancelVanillaAttackWhileHoldingGun(CallbackInfoReturnable<Boolean> cir) {
        if (!tacz$holdingWeapon()) {
            return;
        }
        tacz$onClickInput(0, this.options.keyAttack, InteractionHand.MAIN_HAND);
        cir.setReturnValue(false);
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void tacz$cancelVanillaContinueAttackWhileHoldingGun(boolean leftClick, CallbackInfo ci) {
        if (!leftClick || !tacz$holdingWeapon()) {
            return;
        }
        tacz$onClickInput(0, this.options.keyAttack, InteractionHand.MAIN_HAND);
        ci.cancel();
    }

    @Inject(method = "continueAttack", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/BlockHitResult;getDirection()Lnet/minecraft/core/Direction;"), cancellable = true)
    private void tacz$onClickInputEvent(boolean leftClick, CallbackInfo ci, @Local BlockHitResult blockHitResult, @Local BlockPos blockPos, @Share("event") LocalRef<InputEvent.InteractionKeyMappingTriggered> eventRef) {
        InputEvent.InteractionKeyMappingTriggered inputEvent = tacz$onClickInput(0, this.options.keyAttack, InteractionHand.MAIN_HAND);
        eventRef.set(inputEvent);
        if (inputEvent.isCanceled()) {
            if (inputEvent.shouldSwingHand()) {
                // addBreakingBlockEffect removed in 26.3
                com.tacz.guns.client.compat.TaczClientAccess.swing(this.player, InteractionHand.MAIN_HAND);
            }
            ci.cancel();
        }
    }

    @ModifyExpressionValue(method = "continueAttack", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;continueDestroyBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z"))
    private boolean tacz$checkHandSwing(boolean original, @Share("event") LocalRef<InputEvent.InteractionKeyMappingTriggered> eventRef) {
        return original && eventRef.get().shouldSwingHand();
    }

    @Inject(method = "startAttack", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/HitResult;getType()Lnet/minecraft/world/phys/HitResult$Type;"), cancellable = true)
    private void tacz$onAttackClickInputEvent(CallbackInfoReturnable<Boolean> cir, @Share("inputEvent") LocalRef<InputEvent.InteractionKeyMappingTriggered> inputEvent, @Local boolean flag) {
        inputEvent.set(tacz$onClickInput(0, this.options.keyAttack, InteractionHand.MAIN_HAND));

        if (inputEvent.get().isCanceled()) {
            if (inputEvent.get().shouldSwingHand())
                com.tacz.guns.client.compat.TaczClientAccess.swing(this.player, InteractionHand.MAIN_HAND);

            cir.setReturnValue(flag);
        }
    }

    @WrapWithCondition(method = "startAttack", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;swing(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/component/SwingAnimation;Z)Z"))
    private boolean tacz$swingHandIfEventPermits(LocalPlayer instance, InteractionHand interactionHand, SwingAnimation animation, boolean fromServer, @Share("inputEvent") LocalRef<InputEvent.InteractionKeyMappingTriggered> inputEvent) {
        return inputEvent.get() == null || inputEvent.get().shouldSwingHand();
    }

    @Inject(method = "startUseItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;", ordinal = 0), cancellable = true)
    private void tacz$callForgeUseInputEvent(CallbackInfo ci, @Share("inputEvent") LocalRef<InputEvent.InteractionKeyMappingTriggered> inputEvent, @Local InteractionHand hand) {
        inputEvent.set(tacz$onClickInput(1, this.options.keyUse, hand));

        if (inputEvent.get().isCanceled()) {
            if (inputEvent.get().shouldSwingHand())
                com.tacz.guns.client.compat.TaczClientAccess.swing(this.player, hand);
            this.rightClickDelay = this.player != null
                    && com.tacz.guns.compat.lrtactical.MeleeCompatItem.isCompatItem(this.player.getMainHandItem())
                    ? 20 : 4;
            ci.cancel();
        }
    }

    @WrapWithCondition(method = "startUseItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;swing(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/component/SwingAnimation;Z)Z"))
    private boolean tacz$onlySwingHandIfNeeded(LocalPlayer instance, InteractionHand interactionHand, SwingAnimation animation, boolean fromServer, @Share("inputEvent") LocalRef<InputEvent.InteractionKeyMappingTriggered> inputEvent) {
        return inputEvent.get() == null || inputEvent.get().shouldSwingHand();
    }

    @Inject(method = "pickBlockOrEntity", at = @At("HEAD"), cancellable = true)
    private void tacz$callInteractionPickInput(CallbackInfo ci) {
        if (tacz$onClickInput(2, this.options.keyPickItem, InteractionHand.MAIN_HAND).isCanceled())
            ci.cancel();
    }

}
