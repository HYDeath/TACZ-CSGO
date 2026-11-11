package com.tacz.guns.compat.lrtactical;

import com.tacz.guns.api.item.builder.GunDurability;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.resource.CommonAssetsManager;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Intersectionf;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class MeleeCombatServer {
   private static final Map<UUID, MeleeCombatServer.PendingAttack> PENDING = new ConcurrentHashMap<>();
   private static final Map<UUID, MeleeCombatServer.PendingMovement> PENDING_MOVEMENTS = new ConcurrentHashMap<>();
   private static final Map<UUID, Long> COOLDOWN_UNTIL = new ConcurrentHashMap<>();
   private static final Map<UUID, Integer> LAST_SEQUENCE = new ConcurrentHashMap<>();
   private static final Map<UUID, EnumMap<MeleeAction, Integer>> COMBOS = new ConcurrentHashMap<>();

   private MeleeCombatServer() {
   }

   public static void prepare(ServerPlayer player, int sequence, MeleeAction action) {
      prepare(player, sequence, action, 0, 0);
   }

   public static void prepare(ServerPlayer player, int sequence, MeleeAction action, int requestedDelayTicks, int requestedCooldownTicks) {
      if (player.isAlive() && !player.isSpectator() && sequence > LAST_SEQUENCE.getOrDefault(player.getUUID(), 0)) {
         ItemStack stack = player.getMainHandItem();
         if (stack.getItem() instanceof MeleeCompatItem item && !GunDurability.isExhausted(stack)) {
            Identifier indexId = item.getGunId(stack);
            MeleeCompatData index = CommonAssetsManager.get().getMeleeIndex(indexId);
            if (index != null && index.data() != null && index.data().attack() != null) {
               long now = player.level().getGameTime();
               if (now >= COOLDOWN_UNTIL.getOrDefault(player.getUUID(), 0L) && !PENDING.containsKey(player.getUUID())) {
                  int combo = COMBOS.computeIfAbsent(player.getUUID(), ignored -> new EnumMap<>(MeleeAction.class)).getOrDefault(action, 0);
                  MeleeCompatData.Attack attack = index.data().attack().get(action, combo);
                  if (attack != null && attack.hitbox() != null) {
                     LAST_SEQUENCE.put(player.getUUID(), sequence);
                     COMBOS.get(player.getUUID()).put(action, combo + 1);
                     int delay = requestedDelayTicks > 0 ? requestedDelayTicks : attack.delay();
                     int cooldown = requestedCooldownTicks > 0 ? requestedCooldownTicks : attack.cooldown();
                     COOLDOWN_UNTIL.put(player.getUUID(), now + Math.max(1, cooldown));
                     PENDING.put(
                        player.getUUID(),
                        new MeleeCombatServer.PendingAttack(
                           indexId,
                           action,
                           sequence,
                           combo,
                           now + Math.max(0, delay),
                           player.level().dimension(),
                           player.getEyePosition(),
                           player.getLookAngle().normalize()
                        )
                     );
                     scheduleMovement(player, indexId, attack.movement(), now);
                     NetworkHandler.sendToClientPlayer(new ServerMessageMeleeAttackAccepted(sequence, action), player);
                  }
               }
            }
         }
      }
   }

   public static void tick(MinecraftServer server) {
      for (ServerPlayer player : server.getPlayerList().getPlayers()) {
         MeleeCombatServer.PendingMovement movement = PENDING_MOVEMENTS.get(player.getUUID());
         if (movement != null && player.level().getGameTime() >= movement.executeAt()) {
            PENDING_MOVEMENTS.remove(player.getUUID(), movement);
            applyMovement(player, movement);
         }

         MeleeCombatServer.PendingAttack pending = PENDING.get(player.getUUID());
         if (pending != null && !player.level().dimension().equals(pending.dimension())) {
            clear(player);
         } else if (pending != null && player.level().getGameTime() >= pending.executeAt()) {
            PENDING.remove(player.getUUID(), pending);
            execute(player, pending);
         }
      }
   }

   private static void execute(ServerPlayer player, MeleeCombatServer.PendingAttack pending) {
      if (player.isAlive() && !player.isSpectator() && player.level().dimension().equals(pending.dimension())) {
         ItemStack stack = player.getMainHandItem();
         if (stack.getItem() instanceof MeleeCompatItem item && !GunDurability.isExhausted(stack) && item.getGunId(stack).equals(pending.indexId())) {
            MeleeCompatData index = CommonAssetsManager.get().getMeleeIndex(pending.indexId());
            if (index != null && index.data() != null && index.data().attack() != null) {
               MeleeCompatData.Attack attack = index.data().attack().get(pending.action(), pending.combo());
               if (attack != null && attack.hitbox() != null) {
                  MeleeCompatData.Hitbox hitbox = attack.hitbox();
                  Vec3 eye = pending.eye();
                  Vec3 look = pending.look();
                  double range = hitbox.maxRange();
                  AABB search = new AABB(eye, eye.add(look.scale(range))).inflate(Math.max(range, Math.max(hitbox.halfWidth(), hitbox.halfHeight())));
                  List<LivingEntity> targets = player.level()
                     .getEntitiesOfClass(LivingEntity.class, search, targetx -> targetx != player && targetx.isAlive() && player.hasLineOfSight(targetx));
                  targets.sort(Comparator.comparingDouble(targetx -> targetx.distanceToSqr(eye)));
                  int remaining = "ray".equals(hitbox.type()) ? hitbox.penetration() + 1 : Integer.MAX_VALUE;
                  boolean hit = false;

                  for (LivingEntity target : targets) {
                     if (intersects(hitbox, player, target, eye, look, range)) {
                        float baseDamage = index.data()
                           .attributes()
                           .apply("minecraft:generic.attack_damage", player.getAttributeValue(Attributes.ATTACK_DAMAGE));
                        hit |= hurt(player, target, baseDamage * attack.factor(), attack.knockback());
                        if (--remaining <= 0) {
                           break;
                        }
                     }
                  }

                  if (hit && player.level() instanceof ServerLevel level) {
                     GunDurability.damage(stack, level, attack.durabilityDamage());
                  }
               }
            }
         }
      }
   }

   private static boolean intersects(MeleeCompatData.Hitbox hitbox, ServerPlayer player, LivingEntity target, Vec3 eye, Vec3 look, double range) {
      Vec3 toTarget = target.getBoundingBox().getCenter().subtract(eye);
      double distance = toTarget.length();
      if (distance > range + target.getBbWidth() * 0.5) {
         return false;
      }

      return switch (hitbox.type()) {
         case "ray" -> target.getBoundingBox().inflate(0.15).clip(eye, eye.add(look.scale(range))).isPresent();
         case "obb" -> intersectsObb(hitbox, player, target, eye, look, range);
         default -> {
            if (distance == 0.0) {
               yield true;
            } else {
               double dot = Math.clamp(look.dot(toTarget.normalize()), -1.0, 1.0);
               yield Math.toDegrees(Math.acos(dot)) <= hitbox.maxAngle() * 0.5;
            }
         }
      };
   }

   private static boolean intersectsObb(MeleeCompatData.Hitbox hitbox, ServerPlayer player, LivingEntity target, Vec3 eye, Vec3 look, double range) {
      Quaternionf rotation = new Quaternionf()
         .rotationYXZ((float)Math.toRadians(-player.getYRot()), (float)Math.toRadians(player.getXRot()), (float)Math.toRadians(hitbox.roll()));
      Vector3f[] axes = new Vector3f[]{new Vector3f(1.0F, 0.0F, 0.0F), new Vector3f(0.0F, 1.0F, 0.0F), new Vector3f(0.0F, 0.0F, 1.0F)};

      for (Vector3f axis : axes) {
         rotation.transform(axis);
      }

      Vec3 center = eye.add(look.scale(range * 0.5));
      AABB box = target.getBoundingBox();
      Vec3 targetCenter = box.getCenter();
      return Intersectionf.testObOb(
         (float)center.x,
         (float)center.y,
         (float)center.z,
         axes[0].x,
         axes[0].y,
         axes[0].z,
         axes[1].x,
         axes[1].y,
         axes[1].z,
         axes[2].x,
         axes[2].y,
         axes[2].z,
         (float)hitbox.halfWidth(),
         (float)hitbox.halfHeight(),
         (float)(range * 0.5),
         (float)targetCenter.x,
         (float)targetCenter.y,
         (float)targetCenter.z,
         1.0F,
         0.0F,
         0.0F,
         0.0F,
         1.0F,
         0.0F,
         0.0F,
         0.0F,
         1.0F,
         (float)(box.getXsize() * 0.5),
         (float)(box.getYsize() * 0.5),
         (float)(box.getZsize() * 0.5)
      );
   }

   private static void scheduleMovement(ServerPlayer player, Identifier indexId, MeleeCompatData.Movement movement, long now) {
      if (movement != null && movement.speed() != 0.0F) {
         MeleeCombatServer.PendingMovement pending = new MeleeCombatServer.PendingMovement(indexId, now + movement.delay(), movement.speed());
         if (movement.delay() == 0) {
            applyMovement(player, pending);
         } else {
            PENDING_MOVEMENTS.put(player.getUUID(), pending);
         }
      }
   }

   private static void applyMovement(ServerPlayer player, MeleeCombatServer.PendingMovement movement) {
      ItemStack stack = player.getMainHandItem();
      if (player.isAlive() && stack.getItem() instanceof MeleeCompatItem item && item.getGunId(stack).equals(movement.indexId())) {
         double factor = player.onGround() ? 1.0 : 0.5;
         Vec3 horizontal = player.getLookAngle().multiply(1.0, 0.0, 1.0);
         if (horizontal.lengthSqr() > 0.0) {
            player.addDeltaMovement(horizontal.normalize().scale(factor * movement.speed()));
         }
      }
   }

   public static void clear(ServerPlayer player) {
      UUID id = player.getUUID();
      PENDING.remove(id);
      PENDING_MOVEMENTS.remove(id);
      COOLDOWN_UNTIL.remove(id);
      LAST_SEQUENCE.remove(id);
      COMBOS.remove(id);
   }

   public static void clearAll() {
      PENDING.clear();
      PENDING_MOVEMENTS.clear();
      COOLDOWN_UNTIL.clear();
      LAST_SEQUENCE.clear();
      COMBOS.clear();
   }

   private static boolean hurt(ServerPlayer player, LivingEntity target, float damage, float knockback) {
      if (target.level() instanceof ServerLevel level) {
         DamageSource var6 = player.damageSources().playerAttack(player);
         if (!target.hurtServer(level, var6, Math.clamp(damage, 0.0F, 100.0F))) {
            return false;
         }

         target.knockback(knockback, Math.sin(Math.toRadians(player.getYRot())), -Math.cos(Math.toRadians(player.getYRot())));
         return true;
      } else {
         return false;
      }
   }

   private record PendingAttack(
      Identifier indexId, MeleeAction action, int sequence, int combo, long executeAt, ResourceKey<Level> dimension, Vec3 eye, Vec3 look
   ) {
   }

   private record PendingMovement(Identifier indexId, long executeAt, float speed) {
   }
}
