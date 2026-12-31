package com.tacz.guns.client.event;

import com.tacz.guns.GunMod;
import com.tacz.guns.client.resource.ClientIndexManager;
import com.tacz.guns.client.resource.LrTacticalCreativeRefresh;
import com.tacz.guns.compat.lrtactical.MeleeCompatClient;
import com.tacz.guns.crafting.GunSmithTableRecipe;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.network.CommonNetworkCache;
import com.tacz.guns.resource.network.DataType;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 当客户端连接到非 TACZ Fabric 服务器（如 Folia/Bukkit）时，
 * 服务器不会发送 s2c_sync_gunpack，导致 CommonNetworkCache 为空。
 *
 * <p><b>修复要点</b>：不再对 index 类型进行直接 Gson 反序列化。
 * {@code CommonGunIndexSerializer} 在反序列化时会立即通过
 * {@code CommonAssetsManager.get().getGunData()} 做交叉引用校验，
 * 若 gunData 还未加载则抛出 "there is no corresponding data file"。
 *
 * <p>正确做法：先收集所有文件的<b>原始 JSON 字符串</b>，再交给
 * {@link CommonNetworkCache#fromNetwork(Map)}，它内部已实现两阶段延迟：
 * 先处理所有 data 类型（GUN_DATA / ATTACHMENT_DATA 等），
 * 再处理 index 类型（GUN_INDEX / ATTACHMENT_INDEX 等，作为 delayed），
 * 此时 gunData 已填充，交叉引用校验自然通过。
 */
@Environment(EnvType.CLIENT)
public class ClientGunPackFallback {
    /**
     * 本地枪包里读到的工作台配方（暂存）。读完后发布到 {@code CommonNetworkCache.tableRecipe} ——
     * 与上游 26.3 的 {@code DataType.RECIPES} 同步通道同一份数据，工作台界面 / JEI / REI 统一从那里读。
     */
    private static final Map<Identifier, com.tacz.guns.resource.pojo.data.recipe.TableRecipe> LOCAL_RECIPES = new LinkedHashMap<>();

    private static void publishLocalRecipes() {
        LOCAL_RECIPES.forEach(CommonNetworkCache.INSTANCE.tableRecipe::putIfAbsent);
    }



    public static void onClientJoin(
            ClientPacketListener handler,
            net.fabricmc.fabric.api.networking.v1.PacketSender sender,
            net.minecraft.client.Minecraft client) {

        if (handler.getConnection() == null || handler.getConnection().isMemoryConnection()) {
            return; // 单人/本地服务器，CommonAssetsManager 会正常初始化
        }

        Path taczDir = FabricLoader.getInstance().getGameDir().resolve("tacz");
        if (!Files.isDirectory(taczDir)) {
            GunMod.LOGGER.warn("[ClientGunPackFallback] tacz/ directory not found.");
            return;
        }

        if (!CommonNetworkCache.INSTANCE.getAllGuns().isEmpty()) {
            // 枪械索引已由服务端 s2c_sync_gunpack（或此前的回退）填充，无需重新灌入。
            // 但 LOCAL_RECIPES 是独立的静态字段，且旧代码把它的填充放在本 guard 之后——
            // 枪械已缓存时本方法直接 return，配方永远不会加载，导致开台配方列表空（问题4）。
            // 工作台配方列表属于"表现层"（客户端职责），craft 校验才是服务端权威
            // （WorkbenchCraftHandler 依据 workbench_recipes.yml，与本地渲染同源于 gunpack，天然同步）。
            // 因此这里与枪械索引是否已加载解耦，只要配方为空就补齐本地配方。
            if (CommonNetworkCache.INSTANCE.tableRecipe.isEmpty()) {
                ensureLocalRecipes(taczDir);
            }
            return; // 服务器已发送 s2c_sync_gunpack，优先使用服务端数据
        }

        GunMod.LOGGER.info("[ClientGunPackFallback] Remote server: no s2c_sync_gunpack. "
                + "Loading local gunpack data as fallback.");

        // Step 1: clear INSTANCE so CommonAssetsManager.get() falls through to
        // CommonNetworkCache.INSTANCE during index deserialization cross-ref lookup.
        // Must happen BEFORE fromNetwork(), not after.
        CommonAssetsManager.clearInstance();

        // Step 2: collect raw JSON strings only — do NOT deserialize here.
        Map<DataType, Map<Identifier, String>> rawCache = new EnumMap<>(DataType.class);
        for (DataType dt : DataType.values()) {
            rawCache.put(dt, new HashMap<>());
        }
        LOCAL_RECIPES.clear();
        collectAllPacks(taczDir, rawCache);

        int gunIndexCount = rawCache.getOrDefault(DataType.GUN_INDEX, Map.of()).size();
        if (gunIndexCount == 0) {
            GunMod.LOGGER.warn("[ClientGunPackFallback] No gun indexes found in local gunpacks.");
            return;
        }

        // Step 3: fromNetwork handles two-phase loading internally:
        //   - non-index types (GUN_DATA, ATTACHMENT_DATA, …) processed first
        //   - index types (GUN_INDEX, ATTACHMENT_INDEX, …) processed as "delayed"
        // When GUN_INDEX is finally deserialized, gunData is already populated
        // so CommonGunIndexSerializer.checkData() succeeds.
        try {
            CommonNetworkCache.INSTANCE.fromNetwork(rawCache);
        } catch (RuntimeException error) {
            GunMod.LOGGER.error("[ClientGunPackFallback] Local gunpack fallback failed; keeping the existing client assets.", error);
            ClientIndexManager.clear();
            ClientIndexManager.reload();
            LrTacticalCreativeRefresh.request();
            return;
        }

        publishLocalRecipes();
        GunMod.LOGGER.info("[ClientGunPackFallback] Loaded {} gun indices and {} workbench recipes from local gunpacks.",
                CommonNetworkCache.INSTANCE.gunIndex.size(), LOCAL_RECIPES.size());

        // Step 4: rebuild client-side index and refresh creative tabs.
        MeleeCompatClient.clear();
        com.tacz.guns.client.gameplay.KnifeGunClient.clear();
        ClientIndexManager.clear();
        ClientIndexManager.reload();
        LrTacticalCreativeRefresh.request();
    }

    /**
     * 只补齐 {@link #LOCAL_RECIPES}，不触碰已加载的枪械/配件索引。
     * 用于枪械索引已由服务端填充、但配方列表尚空的场景（问题4）。
     * 遍历 {@code tacz/<pack>/data/<namespace>/recipe/**.json}，与 {@link #collectNamespace} 内
     * {@code readRecipes} 完全一致（收集未初始化的 TableRecipe，首次 init 留给开台时的 addRecipe）。
     */
    private static void ensureLocalRecipes(Path taczDir) {
        try {
            for (Path packDir : packDirs(taczDir)) {
                Path dataRoot = packDir.resolve("data");
                if (!Files.isDirectory(dataRoot)) continue;
                try (DirectoryStream<Path> namespaces = Files.newDirectoryStream(dataRoot)) {
                    for (Path nsDir : namespaces) {
                        if (Files.isDirectory(nsDir)) {
                            readRecipes(nsDir.resolve("recipe"), nsDir.getFileName().toString());
                            readRecipes(nsDir.resolve("recipes"), nsDir.getFileName().toString());
                        }
                    }
                } catch (IOException e) {
                    GunMod.LOGGER.warn("[ClientGunPackFallback] Error scanning {}: {}", dataRoot, e.getMessage());
                }
            }
        } catch (IOException e) {
            GunMod.LOGGER.warn("[ClientGunPackFallback] Failed to scan tacz/ for recipes: {}", e.getMessage());
        }
        publishLocalRecipes();
        GunMod.LOGGER.info("[ClientGunPackFallback] Recipe-only backfill loaded {} workbench recipe(s).",
                LOCAL_RECIPES.size());
    }

    // ── Pack collection ────────────────────────────────────────────────────────

    private static void collectAllPacks(Path taczDir,
                                        Map<DataType, Map<Identifier, String>> out) {
        try {
            for (Path packDir : packDirs(taczDir)) {
                collectPack(packDir, out);
            }
        } catch (IOException e) {
            GunMod.LOGGER.warn("[ClientGunPackFallback] Failed to scan tacz/: {}", e.getMessage());
        }
    }

    /** In the order of their names: the order of a folder listing differs from one system to the next. */
    private static List<Path> packDirs(Path taczDir) throws IOException {
        List<Path> result = new ArrayList<>();
        try (DirectoryStream<Path> packs = Files.newDirectoryStream(taczDir)) {
            for (Path packDir : packs) {
                if (Files.isDirectory(packDir)) result.add(packDir);
            }
        }
        result.sort(Comparator.comparing(path -> path.getFileName().toString()));
        return result;
    }

    private static void collectPack(Path packDir, Map<DataType, Map<Identifier, String>> out) {
        Path dataRoot = packDir.resolve("data");
        if (!Files.isDirectory(dataRoot)) return;
        try (DirectoryStream<Path> namespaces = Files.newDirectoryStream(dataRoot)) {
            for (Path nsDir : namespaces) {
                if (Files.isDirectory(nsDir)) {
                    collectNamespace(nsDir.getFileName().toString(), nsDir, out);
                }
            }
        } catch (IOException e) {
            GunMod.LOGGER.warn("[ClientGunPackFallback] Error scanning {}: {}", dataRoot, e.getMessage());
        }
    }

    private static void collectNamespace(String namespace, Path nsDir,
                                         Map<DataType, Map<Identifier, String>> out) {
        // Data types — processed first inside fromNetwork (non-delayed)
        readDir(nsDir.resolve("data/guns"),        namespace, out.get(DataType.GUN_DATA));
        readDir(nsDir.resolve("data/attachments"), namespace, out.get(DataType.ATTACHMENT_DATA));
        readDir(nsDir.resolve("data/blocks"),      namespace, out.get(DataType.BLOCK_DATA));
        // 配件兼容表允许嵌套路径（尤其 allow_attachments/<gun>.json），ID 必须保留相对路径。
        readDirRecursive(nsDir.resolve("tacz_tags/attachments"), namespace,
                out.get(DataType.ATTACHMENT_TAGS));
        // Recipe filters — also non-delayed, MUST load before BLOCK_INDEX so
        // CommonBlockIndex.checkData() can resolve the filter reference (e.g. "tacz:default").
        // Without this, gun_smith_table's block index fails with
        // "there is no corresponding data file" and every workbench (plus the
        // creative-tab icon, which renders gun_smith_table's client index) vanishes.
        // Path convention matches FileToIdConverter.json("recipe_filters"):
        //   data/<namespace>/recipe_filters/default.json -> <namespace>:default
        readFilters(nsDir, namespace, out.get(DataType.RECIPE_FILTER));

        // Index types — deferred inside fromNetwork until data is loaded
        readDir(nsDir.resolve("index/guns"),        namespace, out.get(DataType.GUN_INDEX));
        readDir(nsDir.resolve("index/attachments"), namespace, out.get(DataType.ATTACHMENT_INDEX));
        readDir(nsDir.resolve("index/ammo"),        namespace, out.get(DataType.AMMO_INDEX));
        readDir(nsDir.resolve("index/blocks"),      namespace, out.get(DataType.BLOCK_INDEX));
        readDir(nsDir.resolve("index/melee"),       namespace, out.get(DataType.MELEE_INDEX));
        readDir(nsDir.resolve("index/throwable"),   namespace, out.get(DataType.THROWABLE_INDEX));
        readRecipes(nsDir.resolve("recipe"), namespace);
        readRecipes(nsDir.resolve("recipes"), namespace);
    }

    private static void readRecipes(Path root, String namespace) {
        if (!Files.isDirectory(root)) return;
        try (var files = Files.walk(root)) {
            files.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().endsWith(".json"))
                    .forEach(file -> {
                        String relative = root.relativize(file).toString().replace('\\', '/');
                        String recipePath = relative.substring(0, relative.length() - 5);
                        if (isHashedDuplicateRecipe(recipePath, root)) return;
                        Identifier id = Identifier.fromNamespaceAndPath(namespace, recipePath);
                        try {
                            String json = Files.readString(file, StandardCharsets.UTF_8);
                            var tableRecipe = CommonAssetsManager.GSON.fromJson(json,
                                    com.tacz.guns.resource.pojo.data.recipe.TableRecipe.class);
                            if (tableRecipe == null || tableRecipe.getMaterials() == null
                                    || tableRecipe.getResult() == null) return;
                            // 只暂存 POJO；GunSmithTableRecipe 由 TimelessAPI 按需构造并 init（届时索引已就绪）。
                            LOCAL_RECIPES.putIfAbsent(id, tableRecipe);
                        } catch (Exception e) {
                            GunMod.LOGGER.warn("[ClientGunPackFallback] Skipping recipe {}: {}",
                                    file, e.getMessage());
                        }
                    });
        } catch (IOException e) {
            GunMod.LOGGER.warn("[ClientGunPackFallback] Failed scanning recipes in {}: {}",
                    root, e.getMessage());
        }
    }

    private static boolean isHashedDuplicateRecipe(String recipePath, Path root) {
        int slash = recipePath.lastIndexOf('/');
        String directory = slash >= 0 ? recipePath.substring(0, slash + 1) : "";
        String fileName = slash >= 0 ? recipePath.substring(slash + 1) : recipePath;
        int dash = fileName.lastIndexOf('-');
        if (dash <= 0) return false;
        String suffix = fileName.substring(dash + 1);
        if (suffix.length() < 8 || suffix.length() > 64
                || !suffix.chars().allMatch(c -> c >= '0' && c <= '9' || c >= 'a' && c <= 'f')) {
            return false;
        }
        return Files.isRegularFile(root.resolve(directory + fileName.substring(0, dash) + ".json"));
    }

    /**
     * Read all {@code *.json} files in {@code dir} into {@code target}.
     * Key: {@code namespace:filename_without_extension}.
     * First-pack-wins: {@code putIfAbsent} matches resource-pack priority semantics.
     * Raw strings only — no Gson parsing here.
     */
    private static void readDir(Path dir, String namespace, Map<Identifier, String> target) {
        if (!Files.isDirectory(dir)) return;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.json")) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                String itemName = name.substring(0, name.length() - 5); // strip ".json"
                Identifier id = Identifier.fromNamespaceAndPath(namespace, itemName);
                target.putIfAbsent(id, Files.readString(file, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            GunMod.LOGGER.warn("[ClientGunPackFallback] Failed reading {}: {}", dir, e.getMessage());
        }
    }

    /** See {@link PackOrder#put}. */
    private static void readFilters(Path nsDir, String namespace, Map<Identifier, String> target) {
        Map<Identifier, String> files = new LinkedHashMap<>();
        readDir(nsDir.resolve("recipe_filters"), namespace, files);
        String pack = nsDir.getParent().getParent().getFileName().toString();
        files.forEach((id, json) -> PackOrder.put(target, id, json, pack, namespace));
    }

    private static void readDirRecursive(Path root, String namespace, Map<Identifier, String> target) {
        if (!Files.isDirectory(root)) return;
        try (var files = Files.walk(root)) {
            files.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().endsWith(".json"))
                    .forEach(file -> {
                        String relative = root.relativize(file).toString().replace('\\', '/');
                        String itemPath = relative.substring(0, relative.length() - 5);
                        Identifier id = Identifier.fromNamespaceAndPath(namespace, itemPath);
                        try {
                            target.putIfAbsent(id, Files.readString(file, StandardCharsets.UTF_8));
                        } catch (IOException e) {
                            GunMod.LOGGER.warn("[ClientGunPackFallback] Failed reading {}: {}",
                                    file, e.getMessage());
                        }
                    });
        } catch (IOException e) {
            GunMod.LOGGER.warn("[ClientGunPackFallback] Failed scanning {}: {}", root, e.getMessage());
        }
    }
}
