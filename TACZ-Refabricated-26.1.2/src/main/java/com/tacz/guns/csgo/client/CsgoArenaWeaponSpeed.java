package com.tacz.guns.csgo.client;

import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import com.tacz.guns.cs2data.Cs2WeaponRegistry;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;

/**
 * Match-only mobility: strip TACZ JSON extras so the server {@code ygcsgo:weapon_speed}
 * modifier is the single source. A fallback is added only when that modifier is missing.
 */
@Environment(EnvType.CLIENT)
public final class CsgoArenaWeaponSpeed {
    private static final Identifier ARENA_SPEED = Identifier.parse("tacz:csgo_arena_speed");
    private static final Identifier SERVER_SPEED = Identifier.parse("ygcsgo:weapon_speed");
    private static final Identifier EXTRA_SPEED = Identifier.parse("tacz:extra_gun_speed");
    private static final Identifier WEIGHT_SPEED = Identifier.parse("tacz:weight_gun_speed");
    private static final double KNIFE_UNITS = 250.0;
    private static final double PISTOL_BOOST = 1.75;
    private static final double KNIFE_BOOST = 1.8;
    private static final double RUN_BOOST = KNIFE_BOOST;
    private static final double PRIMARY_BOOST = 1.75;
    private static final double RIFLE_BOOST = PRIMARY_BOOST + 0.05;

    private CsgoArenaWeaponSpeed() {}

    public static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null) return;
        apply(player, player.getMainHandItem(), player.getAttribute(Attributes.MOVEMENT_SPEED));
    }

    public static boolean apply(LivingEntity shooter, ItemStack stack, AttributeInstance speed) {
        if (speed == null) return false;
        if (!CsgoNametagHider.matchActive()) {
            speed.removeModifier(ARENA_SPEED);
            return false;
        }
        speed.removeModifier(EXTRA_SPEED);
        speed.removeModifier(WEIGHT_SPEED);
        if (speed.getModifier(SERVER_SPEED) != null) {
            speed.removeModifier(ARENA_SPEED);
            return true;
        }
        String id = heldId(stack);
        Cs2WeaponDefinition definition = id == null ? null : Cs2WeaponRegistry.get().resolveGun(id);
        double units = definition == null ? fallbackUnits(id) : definition.maxSpeedCs(
                definition.usesSecondaryWhenScoped() && IGunOperator.fromLivingEntity(shooter).getSynIsAiming());
        double amount = modifierAmount(shooter, units, runBoostFor(id, definition));
        AttributeModifier current = speed.getModifier(ARENA_SPEED);
        if (Math.abs(amount) < 1.0e-6) {
            if (current != null) speed.removeModifier(ARENA_SPEED);
            return true;
        }
        if (current == null || current.amount() != amount) {
            speed.removeModifier(ARENA_SPEED);
            speed.addTransientModifier(new AttributeModifier(
                    ARENA_SPEED, amount, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
        }
        return true;
    }

    private static double modifierAmount(LivingEntity shooter, double units, double runBoost) {
        double run = units / KNIFE_UNITS * runBoost - 1.0;
        if (shooter.isCrouching() || shooter.isShiftKeyDown()) {
            return units / KNIFE_UNITS - 1.0;
        }
        if (CsgoWalkKey.held()) {
            return (1.0 + run) * (1.0 / runBoost) - 1.0;
        }
        return run;
    }

    static double runBoostFor(String gunId, Cs2WeaponDefinition definition) {
        String category = definition != null && definition.category != null ? definition.category : "";
        String kind = category.toLowerCase(Locale.ROOT);
        if (kind.equals("pistol") || kind.equals("taser")) return PISTOL_BOOST;
        if (kind.equals("melee") || kind.equals("knife")) {
            return KNIFE_BOOST;
        }
        if (kind.equals("grenade") || kind.equals("c4") || kind.equals("bomb")) {
            return RUN_BOOST;
        }
        if (kind.equals("rifle")) return RIFLE_BOOST;
        if (kind.equals("smg") || kind.equals("sniper") || kind.equals("shotgun")
                || kind.equals("lmg") || kind.equals("heavy") || kind.equals("machinegun")) {
            return PRIMARY_BOOST;
        }
        return guessBoost(gunId);
    }

    static double guessBoost(String gunId) {
        if (gunId == null || gunId.isBlank()) return PISTOL_BOOST;
        String id = gunId.toLowerCase(Locale.ROOT);
        if (id.contains("knife") || id.contains("karambit") || id.contains("bayonet")
                || id.contains("melee") || id.startsWith("cs2knife:")) {
            return KNIFE_BOOST;
        }
        if (id.contains("c4") || id.contains(":bomb")
                || id.contains("flash") || id.contains("smoke") || id.contains("grenade")
                || id.contains("molotov") || id.contains("incendiary") || id.contains("incgrenade") || id.contains("decoy") || id.contains("m67")
                || id.contains("rgn")) {
            return RUN_BOOST;
        }
        if (id.contains("zeus") || id.contains("taser") || id.startsWith("x27:")
                || id.contains("glock") || id.contains("usp") || id.contains("deagle")
                || id.contains("p250") || id.contains("cz75") || id.contains("pistol")
                || id.contains("tec9") || id.contains("five") || id.contains("r8")
                || id.contains("revolver")) {
            return PISTOL_BOOST;
        }
        if (looksLikeRifle(id)) return RIFLE_BOOST;
        return PRIMARY_BOOST;
    }

    static boolean looksLikeRifle(String gunId) {
        if (gunId == null || gunId.isBlank()) return false;
        String id = gunId.toLowerCase(Locale.ROOT);
        if (id.contains("g3sg") || id.contains("scar20") || id.contains("scar-20")
                || id.contains("ssg08") || id.contains("awp")) {
            return false;
        }
        return id.contains("ak47") || id.contains(":ak") || id.contains("galil")
                || id.contains("famas") || id.contains("aug") || id.contains("sg553")
                || id.contains("sg551") || id.contains("m4a") || id.contains("m4_");
    }

    private static String heldId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        IGun iGun = IGun.getIGunOrNull(stack);
        if (iGun != null) return iGun.getGunId(stack).toString();
        if (stack.getItem() instanceof ThrowableCompatItem throwable) {
            Identifier throwableId = throwable.getThrowableId(stack);
            if (throwableId != null) return throwableId.toString();
        }
        Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return itemId == null ? null : itemId.toString();
    }

    static double fallbackUnits(String gunId) {
        if (gunId == null || gunId.isBlank()) return 240;
        String id = gunId.toLowerCase(Locale.ROOT);
        int colon = id.indexOf(':');
        String namespace = colon < 0 ? "" : id.substring(0, colon);
        String path = colon < 0 ? id : id.substring(colon + 1);
        if (namespace.equals("cs2knife") || path.startsWith("m9") || path.contains("slaughter")
                || id.contains("knife") || id.contains("karambit") || id.contains("bayonet")
                || id.contains("c4") || id.contains(":bomb")) {
            return 250;
        }
        if (id.contains("flash") || id.contains("smoke") || id.contains("grenade")
                || id.contains("molotov") || id.contains("incendiary") || id.contains("incgrenade") || id.contains("decoy") || id.contains("m67")
                || id.contains("rgn")) {
            return 245;
        }
        if (id.contains("negev")) return 150;
        if (id.contains("m249")) return 195;
        if (id.contains("awp")) return 200;
        if (id.contains("sg553") || id.contains("sg551") || id.contains("sawed")) return 210;
        if (id.contains("ak47") || id.contains(":ak") || id.contains("galil")
                || id.contains("g3sg") || id.contains("scar") || id.contains("xm1014")) {
            return 215;
        }
        if (id.contains("zeus") || id.startsWith("x27:") || id.contains("mp7")
                || id.contains("nova") || id.contains("famas") || id.contains("aug")) {
            return 220;
        }
        if (id.contains("m4a") || id.contains("mag7") || id.contains("ssg")) return 225;
        if (id.contains("deagle") || id.contains("p90") || id.contains("ump")) return 230;
        if (id.contains("mp5")) return 235;
        if (id.contains("r8") || id.contains("revolver")) return 180;
        return 240;
    }
}
