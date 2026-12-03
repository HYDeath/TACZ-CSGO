package com.tacz.guns.resource.manager;

import com.google.common.collect.Maps;
import com.google.gson.JsonParseException;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.vmlib.LuaLibrary;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.jetbrains.annotations.NotNull;
import org.luaj.vm2.*;
import org.luaj.vm2.compiler.LuaC;
import org.luaj.vm2.lib.Bit32Lib;
import org.luaj.vm2.lib.PackageLib;
import org.luaj.vm2.lib.TableLib;
import org.luaj.vm2.lib.jse.JseBaseLib;
import org.luaj.vm2.lib.jse.JseMathLib;
import org.luaj.vm2.lib.jse.JseStringLib;
import org.slf4j.Marker;
import org.slf4j.MarkerFactory;

import java.io.IOException;
import java.io.Reader;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public class ScriptManager extends SimplePreparableReloadListener<List<Map.Entry<String, Supplier<LuaTable>>>> implements IdentifiableResourceReloadListener {
    private static final Marker MARKER = MarkerFactory.getMarker("ScriptLoader");
    private Globals globals;
    private final Map<String, Supplier<LuaTable>> scriptLoaders = Maps.newHashMap();
    private final FileToIdConverter filetoidconverter;
    private final List<LuaLibrary> libraries;

    public ScriptManager(FileToIdConverter converter, List<LuaLibrary> libraries) {
        this.filetoidconverter = converter;
        this.libraries = libraries;
    }

    @Override
    @NotNull
    protected List<Map.Entry<String, Supplier<LuaTable>>> prepare(ResourceManager pResourceManager, ProfilerFiller pProfiler) {
        // 初始化 globals
        initGlobals();
        // 打包加载函数，设置 globals 的 preload
        List<Map.Entry<String, Supplier<LuaTable>>> output = new ArrayList<>();
        for (Map.Entry<Identifier, Resource> entry : filetoidconverter.listMatchingResources(pResourceManager).entrySet()) {
            var wrappedEntry = wrapLoadingFunction(entry.getKey(), entry.getValue());
            output.add(wrappedEntry);
            globals.get("package").get("preload").set(wrappedEntry.getKey(), new LuaFunction() {
                @Override
                public LuaValue call(LuaValue modname, LuaValue env) {
                    return wrappedEntry.getValue().get();
                }
            });
        }
        return output;
    }

    @Override
    protected void apply(List<Map.Entry<String, Supplier<LuaTable>>> pObject, ResourceManager pResourceManager, ProfilerFiller pProfiler) {
        scriptLoaders.clear();
        pObject.forEach(entry -> scriptLoaders.put(entry.getKey(), entry.getValue()));
    }

    private Map.Entry<String, Supplier<LuaTable>> wrapLoadingFunction(Identifier rawResourceLocation, Resource resource) {
        Identifier resourceLocation = filetoidconverter.fileToId(rawResourceLocation);
        String moduleName = getModuleName(resourceLocation);
        return new AbstractMap.SimpleEntry<>(moduleName, new Supplier<>() {
            private LuaTable loaded = null;

            @Override
            public LuaTable get() {
                if (loaded != null) {
                    return loaded;
                }
                try (Reader reader = resource.openAsReader()) {
                    LuaValue chunk = globals.load(reader, moduleName);
                    loaded = chunk.call().checktable(1);
                    return loaded;
                } catch (IllegalArgumentException | IOException | JsonParseException | LuaError jsonparseexception) {
                    GunMod.LOGGER.warn(MARKER, "Failed to read script file: {}", resourceLocation);
                }
                return null;
            }
        });
    }

    private void initGlobals() {
        globals = secureStandardGlobals();
        //LuaJC.install(globals);
        if (libraries != null) {
            libraries.forEach(library -> library.install(globals));
        }
    }

    private String getModuleName(Identifier resourceLocation) {
        return resourceLocation.getNamespace() + "_" + resourceLocation.getPath();
    }

    public LuaTable getScript(Identifier id) {
        Supplier<LuaTable> loader = scriptLoaders.get(getModuleName(id));
        return loader == null ? null : loader.get();
    }

    static Globals secureStandardGlobals() {
        Globals globals = new Globals();
        globals.load(new JseBaseLib());
        PackageLib packageLib = new PackageLib();
        globals.load(packageLib);
        globals.load(new Bit32Lib());
        globals.load(new TableLib());
        globals.load(new JseStringLib());
        // No CoroutineLib
        globals.load(new JseMathLib());
        // No JseIoLib
        // No JseOsLib
        // No LuajavaLib
        LoadState.install(globals);
        LuaC.install(globals);
        // Scripts can come from resource packs a server pushes to the client. LuaJ's default
        // require searchers read Lua files from the file system and instantiate any Java class by
        // name (require("org.luaj.vm2.lib.jse.LuajavaLib") hands out full Java access), and
        // dofile/loadfile read arbitrary files. Pack modules only ever resolve through
        // package.preload, so keep that searcher alone.
        LuaTable searchers = new LuaTable();
        searchers.set(1, packageLib.preload_searcher);
        LuaValue packageTable = globals.get("package");
        packageTable.set("searchers", searchers);
        packageTable.set("path", LuaValue.valueOf(""));
        packageTable.set("loadlib", LuaValue.NIL);
        globals.set("dofile", LuaValue.NIL);
        globals.set("loadfile", LuaValue.NIL);
        return globals;
    }

    public static final Identifier ID = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "script_manager");

    @Override
    public Identifier getFabricId() {
        return ID;
    }
}
