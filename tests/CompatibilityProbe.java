package knoxstickaim;

import me.zed_0xff.zombie_buddy.PatchEngine;
import zombie.iso.Vector2;

/** Check the packaged mod against real game classes without starting a game. */
public final class CompatibilityProbe {
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    public static void main(String[] args) throws Exception {
        ClassLoader loader = CompatibilityProbe.class.getClassLoader();
        PatchEngine.applyPatches("knoxstickaim", loader);
        for (String name : new String[]{"zombie.input.AimingMode",
                "zombie.characters.component.CharacterInputComponent", "zombie.iso.sprite.IsoReticle"}) {
            Class.forName(name, false, loader).getDeclaredMethods();
        }
        Vector2 cursor = new Vector2();
        StickAim.radialPosition(cursor, 640, 400, 1280, 800, 0, 0, 0);
        check(cursor.x == 640 && cursor.y == 400, "center");
        StickAim.radialPosition(cursor, 640, 400, 1280, 800, 1, 0, 1);
        check(cursor.x == 1248 && cursor.y == 400, "right edge");
        check(StickAim.stickTravel(.15f) == 0, "dead zone");
        float first = StickAim.advanceOutwardTravel(1, .016f);
        float second = StickAim.advanceOutwardTravel(1, .016f);
        check(first > 0 && first < second && second < 1, "outward ramp");
        check(StickAim.advanceOutwardTravel(0, .016f) == 0, "release");
        check(TargetLock.releaseTimer(0, 1, 7) == 7, "lock timer starts");
        check(TargetLock.releaseTimer(7, 1, 8) == 7, "lock timer holds");
        check(TargetLock.releaseTimer(7, .8f, 9) == 0, "lock timer clears");
        check(TargetLock.updateTrim(0, 1, 20, 1) == 20, "trim bound");
        check(!AimHud.draw(), "inactive HUD");
        System.out.println("Knox Stick Aim checks passed");
    }
}
