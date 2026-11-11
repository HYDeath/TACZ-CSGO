package cn.sh1rocu.tacz.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ClipContext.class)
public class ClipContextMixin {
    /**
     * 该 WrapOperation 注入点在构造函数 &lt;init&gt; 内、super() 完成之前，
     * 此时 this 仍是 uninitializedThis。原先写成实例方法，调用它时需要隐式传入 this，
     * 但 this 尚未初始化完毕，导致 JVM 字节码校验失败：
     * VerifyError: Bad type on operand stack（uninitializedThis 不能赋值给 ClipContext）。
     * 改为 static 方法即可避免隐式 this 参数，绕开这个校验限制。
     */
    @WrapOperation(
            method = "<init>",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/phys/shapes/CollisionContext;of(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/phys/shapes/CollisionContext;"
            )
    )
    private static CollisionContext tacz$modifyCollisionContext(Entity entity, Operation<CollisionContext> operation) {
        if (entity == null) {
            return CollisionContext.empty();
        }
        return operation.call(entity);
    }
}