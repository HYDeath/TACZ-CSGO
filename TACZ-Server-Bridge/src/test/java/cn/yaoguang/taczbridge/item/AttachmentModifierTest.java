package cn.yaoguang.taczbridge.item;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AttachmentModifierTest {
    private static AttachmentModifier mod(double addend, double percent, double multiplier) {
        return new AttachmentModifier(addend, percent, multiplier, null);
    }

    private static AttachmentModifier fn(String function) {
        return new AttachmentModifier(0.0, 0.0, 1.0, function);
    }

    @Test
    void noModifiersLeaveTheBaseAlone() {
        assertEquals(9.0, AttachmentModifier.eval(List.of(), 9.0));
    }

    /** (base + Σaddend) × (1 + Σpercent) × Πmultiplier, as in the mod's AttachmentPropertyManager. */
    @Test
    void combinesAddendPercentAndMultiplierLikeTheMod() {
        List<AttachmentModifier> modifiers = List.of(mod(1.0, 0.10, 1.0), mod(0.0, 0.15, 0.9), mod(2.0, 0.0, 0.5));
        assertEquals((9.0 + 3.0) * 1.25 * 0.45, AttachmentModifier.eval(modifiers, 9.0), 1e-9);
    }

    @Test
    void negativePercentSumAndNegativeMultiplierClampAtZero() {
        assertEquals(0.0, AttachmentModifier.eval(List.of(mod(0.0, -1.5, 1.0)), 9.0));
        assertEquals(0.0, AttachmentModifier.eval(List.of(mod(0.0, 0.0, -2.0)), 9.0));
    }

    /** The functions shipped in the bundled packs (ammo_mod_fmj / slug / he). */
    @Test
    void evaluatesTheFunctionsGunPacksUse() {
        String pierce = "if (x > 2) then y = x + 2 else y = x end";
        assertEquals(5.0, AttachmentModifier.eval(List.of(fn(pierce)), 3.0));
        assertEquals(1.0, AttachmentModifier.eval(List.of(fn(pierce)), 1.0));

        String armorIgnore = "if (x > 0.5) then y = x*1.5 else y = x*1.75 end";
        assertEquals(0.9, AttachmentModifier.eval(List.of(fn(armorIgnore)), 0.6), 1e-9);
        assertEquals(0.4375, AttachmentModifier.eval(List.of(fn(armorIgnore)), 0.25), 1e-9);

        assertEquals(1.0, AttachmentModifier.eval(List.of(fn("y = 1")), 4.0));
    }

    @Test
    void functionSeesTheModifiedValueAsXAndTheBaseAsR() {
        AttachmentModifier modifier = new AttachmentModifier(0.0, 0.0, 2.0, "if (x > 20) then y = r + 5 else y = x * 3 end");
        assertEquals(17.0, AttachmentModifier.eval(List.of(modifier), 12.0));
        assertEquals(12.0, AttachmentModifier.eval(List.of(modifier), 2.0));
    }

    @Test
    void functionIsCaseInsensitiveAndHandlesPrecedence() {
        assertEquals(14.0, AttachmentModifier.eval(List.of(fn("Y = 2 + X * 3")), 4.0));
        assertEquals(18.0, AttachmentModifier.eval(List.of(fn("y = (2 + x) * 3")), 4.0));
        assertEquals(16.0, AttachmentModifier.eval(List.of(fn("y = x ^ 2")), 4.0));
        assertEquals(3.0, AttachmentModifier.eval(List.of(fn("y = math.min(x, 3)")), 4.0));
        assertEquals(7.0, AttachmentModifier.eval(List.of(fn("if (x + 1) >= 5 then y = 7 else y = 0 end")), 4.0));
    }

    /** The mod keeps the value when a script fails; so does the server. */
    @Test
    void unsupportedOrBrokenFunctionKeepsTheValue() {
        assertEquals(4.0, AttachmentModifier.eval(List.of(fn("y = os.time()")), 4.0));
        assertEquals(4.0, AttachmentModifier.eval(List.of(fn("y = ")), 4.0));
        assertEquals(4.0, AttachmentModifier.eval(List.of(fn("if x > 9 then y = 1 end")), 4.0));
        assertEquals(4.0, AttachmentModifier.eval(List.of(fn("y = x / 0")), 4.0));
    }
}
