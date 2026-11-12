package com.tacz.guns.compat.lrtactical;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.annotations.SerializedName;
import net.minecraft.resources.Identifier;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Data contract for the GPL-3.0 LR Tactical melee index format. */
public final class MeleeCompatData {
    @SerializedName("name")
    private String name = "unknown.lrtactical.name";
    @SerializedName("tooltip")
    private String tooltip;
    @SerializedName("type")
    private String type = "lrtactical:normal";
    @SerializedName("base_item")
    private String baseItem = "lrtactical:melee";
    @SerializedName("data")
    private WeaponData data;

    public String name() { return name; }
    public String tooltip() { return tooltip; }
    public String type() { return type; }
    public String baseItem() { return baseItem; }
    public WeaponData data() { return data; }

    public static final class WeaponData {
        @SerializedName("attributes")
        private Attributes attributes = new Attributes();
        @SerializedName("draw_time")
        private int drawTime;
        @SerializedName("put_away_time")
        private int putAwayTime;
        @SerializedName("attack")
        private AttackSet attack = new AttackSet();
        @SerializedName("max_durability")
        private int maxDurability;
        @SerializedName("enchantment_value")
        private int enchantmentValue = 14;

        public Attributes attributes() { return attributes; }
        public int drawTime() { return drawTime; }
        public int putAwayTime() { return putAwayTime; }
        public AttackSet attack() { return attack; }
        public int maxDurability() { return Math.max(0, maxDurability); }
        public int enchantmentValue() { return Math.max(0, enchantmentValue); }
    }

    public enum AttributeOperation {
        ADDITION,
        MULTIPLY_BASE,
        MULTIPLY_TOTAL;

        private static AttributeOperation parse(String value) {
            if (value == null) return ADDITION;
            return switch (value) {
                case "percent" -> MULTIPLY_BASE;
                case "multiply" -> MULTIPLY_TOTAL;
                default -> ADDITION;
            };
        }
    }

    public record Attribute(Identifier id, float amount, AttributeOperation operation) {}

    public static final class Attributes {
        private Map<Identifier, Attribute> values = Map.of();

        public List<Attribute> values() { return List.copyOf(values.values()); }

        public Attribute get(String id) {
            Identifier parsed = Identifier.tryParse(id);
            if (parsed != null && values.containsKey(parsed)) return values.get(parsed);
            if (id.startsWith("minecraft:")) {
                Identifier legacy = Identifier.tryParse(id.substring("minecraft:".length()));
                return legacy == null ? null : values.get(legacy);
            }
            return null;
        }

        public float apply(String id, double baseValue) {
            Attribute attribute = get(id);
            if (attribute == null) return (float) baseValue;
            return switch (attribute.operation()) {
                case ADDITION -> attribute.amount();
                case MULTIPLY_BASE -> (float) (baseValue * (1.0 + attribute.amount()));
                case MULTIPLY_TOTAL -> (float) (baseValue * (1.0 + attribute.amount()));
            };
        }

        public static final class Deserializer implements JsonDeserializer<Attributes> {
            @Override
            public Attributes deserialize(JsonElement json, Type type, JsonDeserializationContext context) throws JsonParseException {
                if (json == null || json.isJsonNull()) return new Attributes();
                if (!json.isJsonObject()) throw new JsonParseException("Expected attributes to be an object");
                Map<Identifier, Attribute> parsed = new LinkedHashMap<>();
                for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject().entrySet()) {
                    Identifier id = Identifier.tryParse(entry.getKey());
                    if (id == null) continue;
                    JsonElement value = entry.getValue();
                    if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
                        parsed.put(id, new Attribute(id, value.getAsFloat(), AttributeOperation.ADDITION));
                    } else if (value.isJsonObject()) {
                        JsonObject object = value.getAsJsonObject();
                        float amount = object.has("amount") ? object.get("amount").getAsFloat() : 0.0f;
                        String operation = object.has("operation") ? object.get("operation").getAsString() : "addition";
                        parsed.put(id, new Attribute(id, amount, AttributeOperation.parse(operation)));
                    }
                }
                Attributes result = new Attributes();
                result.values = Map.copyOf(parsed);
                return result;
            }
        }
    }

    public static final class AttackSet {
        private List<Attack> left = List.of();
        private List<Attack> right = List.of();

        public Attack get(MeleeAction action, long combo) {
            List<Attack> attacks = action == MeleeAction.LEFT ? left : right;
            return attacks.isEmpty() ? null : attacks.get((int) Math.floorMod(combo, attacks.size()));
        }

        public boolean hasAny() { return !left.isEmpty() || !right.isEmpty(); }

        public List<Attack> all() {
            List<Attack> result = new ArrayList<>(left);
            result.addAll(right);
            return List.copyOf(result);
        }

        public static final class Deserializer implements JsonDeserializer<AttackSet> {
            @Override
            public AttackSet deserialize(JsonElement json, Type type, JsonDeserializationContext context) throws JsonParseException {
                if (json == null || json.isJsonNull()) return new AttackSet();
                if (!json.isJsonObject()) throw new JsonParseException("Expected attack to be an object");
                JsonObject object = json.getAsJsonObject();
                AttackSet result = new AttackSet();
                result.left = List.copyOf(readAttacks(object.get("attack_left"), context));
                result.right = List.copyOf(readAttacks(object.get("attack_right"), context));
                return result;
            }

            private static List<Attack> readAttacks(JsonElement element, JsonDeserializationContext context) {
                if (element == null || element.isJsonNull()) return List.of();
                List<Attack> attacks = new ArrayList<>();
                if (element.isJsonArray()) {
                    for (JsonElement child : element.getAsJsonArray()) attacks.add(context.deserialize(child, Attack.class));
                } else if (element.isJsonObject()) {
                    attacks.add(context.deserialize(element, Attack.class));
                } else {
                    throw new JsonParseException("Expected melee action to be an object or array");
                }
                return attacks;
            }
        }
    }

    public static final class Attack {
        @SerializedName("factor")
        private float factor = 1.0f;
        @SerializedName("knockback")
        private float knockback = 0.02f;
        @SerializedName("cooldown")
        private int cooldown = 20;
        @SerializedName("delay")
        private int delay;
        @SerializedName("durability_damage")
        private int durabilityDamage = 1;
        @SerializedName("hitbox")
        private Hitbox hitbox = Hitbox.defaultCone();
        @SerializedName("movement")
        private Movement movement;

        public float factor() { return factor; }
        public float knockback() { return knockback; }
        public int cooldown() { return Math.max(0, cooldown); }
        public int delay() { return Math.max(0, delay); }
        public int durabilityDamage() { return Math.max(0, durabilityDamage); }
        public Hitbox hitbox() { return hitbox; }
        public Movement movement() { return movement; }
    }

    public static final class Movement {
        @SerializedName("delay")
        private int delay;
        @SerializedName("speed")
        private float speed = 0.5f;

        public int delay() { return Math.max(0, delay); }
        public float speed() { return speed; }
    }

    public static final class Hitbox {
        @SerializedName("type")
        private String type;
        @SerializedName("max_range")
        private double maxRange;
        @SerializedName("max_angle")
        private double maxAngle;
        @SerializedName("penetration")
        private int penetration;
        @SerializedName("exclude_self")
        private boolean excludeSelf = true;
        @SerializedName("half_width")
        private double halfWidth = 0.5;
        @SerializedName("half_height")
        private double halfHeight = 0.5;
        @SerializedName("roll")
        private float roll;

        private static Hitbox defaultCone() {
            Hitbox result = new Hitbox();
            result.type = "cone";
            result.maxRange = 3.5;
            result.maxAngle = 60.0;
            return result;
        }

        public String type() { return type; }
        public double maxRange() { return Math.clamp(maxRange, 0.25, 16.0); }
        public double maxAngle() { return Math.clamp(maxAngle, 1.0, 360.0); }
        public int penetration() { return Math.clamp(penetration, 0, 32); }
        public boolean excludeSelf() { return excludeSelf; }
        public double halfWidth() { return Math.clamp(halfWidth, 0.05, 8.0); }
        public double halfHeight() { return Math.clamp(halfHeight, 0.05, 8.0); }
        public float roll() { return Math.clamp(roll, -360.0f, 360.0f); }

        public static final class Deserializer implements JsonDeserializer<Hitbox> {
            @Override
            public Hitbox deserialize(JsonElement json, Type type, JsonDeserializationContext context) throws JsonParseException {
                if (json == null || json.isJsonNull()) return defaultCone();
                if (!json.isJsonObject()) throw new JsonParseException("Expected hitbox to be an object");
                JsonObject object = json.getAsJsonObject();
                if (!object.has("type")) throw new JsonParseException("Missing hitbox type");
                String hitboxType = object.get("type").getAsString();
                if (!hitboxType.equals("cone") && !hitboxType.equals("ray") && !hitboxType.equals("obb")) {
                    throw new JsonParseException("Unknown hitbox type: " + hitboxType);
                }
                Hitbox result = new Hitbox();
                result.type = hitboxType;
                result.maxRange = getDouble(object, "max_range", hitboxType.equals("obb") ? 4.0 : 2.5);
                result.maxAngle = getDouble(object, "max_angle", 90.0);
                result.penetration = getInt(object, "penetration", 0);
                result.excludeSelf = getBoolean(object, "exclude_self", true);
                result.halfWidth = getDouble(object, "half_width", 0.5);
                result.halfHeight = getDouble(object, "half_height", 0.5);
                result.roll = (float) getDouble(object, "roll", 0.0);
                return result;
            }

            private static double getDouble(JsonObject object, String key, double fallback) {
                return object.has(key) ? object.get(key).getAsDouble() : fallback;
            }

            private static int getInt(JsonObject object, String key, int fallback) {
                return object.has(key) ? object.get(key).getAsInt() : fallback;
            }

            private static boolean getBoolean(JsonObject object, String key, boolean fallback) {
                return object.has(key) ? object.get(key).getAsBoolean() : fallback;
            }
        }
    }
}
