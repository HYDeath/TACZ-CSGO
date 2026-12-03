package com.tacz.guns.resource.manager;

import org.junit.jupiter.api.Test;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.lib.ZeroArgFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScriptSandboxTest {
    @Test
    void requireCannotInstantiateJavaClasses() {
        Globals globals = ScriptManager.secureStandardGlobals();
        assertThrows(LuaError.class, () -> globals.load(
                "return require('org.luaj.vm2.lib.jse.LuajavaLib')").call());
        assertTrue(globals.get("luajava").isnil());
    }

    @Test
    void fileLoadersAreGone() {
        Globals globals = ScriptManager.secureStandardGlobals();
        assertTrue(globals.get("dofile").isnil());
        assertTrue(globals.get("loadfile").isnil());
        assertThrows(LuaError.class, () -> globals.load("return require('build')").call());
    }

    @Test
    void preloadedModulesStillResolve() {
        Globals globals = ScriptManager.secureStandardGlobals();
        LuaTable module = new LuaTable();
        module.set("value", 7);
        globals.get("package").get("preload").set("tacz_test_module", new ZeroArgFunction() {
            @Override
            public LuaValue call() {
                return module;
            }
        });
        assertEquals(7, globals.load("return require('tacz_test_module').value").call().toint());
    }
}
