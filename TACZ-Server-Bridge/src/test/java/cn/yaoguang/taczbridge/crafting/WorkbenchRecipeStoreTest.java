package cn.yaoguang.taczbridge.crafting;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WorkbenchRecipeStoreTest {
    @Test
    void throwableResultTypeSupportsTheRestrictedCanonicalRecipe() {
        assertEquals(WorkbenchRecipeStore.ResultType.THROWABLE,
                WorkbenchRecipeStore.parseResultType("THROWABLE"));
    }

    @Test
    void throwableStoreAcceptsOnlyCanonicalC4QuantityOne() {
        WorkbenchRecipeStore.validateThrowableResult(
                WorkbenchRecipeStore.ResultType.THROWABLE, "lrtactical:c4", 1);
        assertThrows(IllegalArgumentException.class, () -> WorkbenchRecipeStore.validateThrowableResult(
                WorkbenchRecipeStore.ResultType.THROWABLE, "lrtactical:smoke", 1));
        assertThrows(IllegalArgumentException.class, () -> WorkbenchRecipeStore.validateThrowableResult(
                WorkbenchRecipeStore.ResultType.THROWABLE, "lrtactical:c4", 2));
    }

    @Test
    void destroyC4CanNeverBeACraftingResult() {
        assertThrows(IllegalArgumentException.class, () -> WorkbenchRecipeStore.validateThrowableResult(
                WorkbenchRecipeStore.ResultType.THROWABLE, "lrtactical:c4_destroy", 1));
    }

    @Test
    void supportedResultTypesStillParse() {
        assertEquals(WorkbenchRecipeStore.ResultType.GUN,
                WorkbenchRecipeStore.parseResultType("gun"));
        assertEquals(WorkbenchRecipeStore.ResultType.MELEE,
                WorkbenchRecipeStore.parseResultType("MELEE"));
    }
}
