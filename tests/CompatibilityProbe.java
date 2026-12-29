package knoxstickaim;

import me.zed_0xff.zombie_buddy.PatchEngine;
import org.lwjgl.util.vector.Vector3f;
import zombie.core.skinnedmodel.model.SkeletonBone;
import zombie.iso.IsoUtils;
import zombie.iso.Vector2;

/** Check the packaged mod against real game classes without starting a game. */
public final class CompatibilityProbe {
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    private static void checkAimPoints() {
        StickAim.configure(40, 55, true);
        check(StickAim.aimBone(false) == SkeletonBone.Bip01_Head, "assist and selection use head");
        check(StickAim.aimBone(true) == SkeletonBone.Bip01_Head, "lock uses head");
        Vector3f point = new Vector3f(10.2f, 19.8f, 2.58f);
        StickAim.resolveAimPoint(point, 10, 20, 2, false);
        check(point.x == 10.2f && point.y == 19.8f && point.z == 2.58f, "follow leaning head");
        point.set(9.3f, 20, 2.09f);
        StickAim.resolveAimPoint(point, 10, 20, 2, true);
        check(point.x == 9.3f && point.z == 2.09f, "follow prone head");
        point.set(Float.NaN, Float.NaN, Float.NaN);
        StickAim.resolveAimPoint(point, 10, 20, 2, false);
        check(point.x == 10 && point.y == 20 && point.z == 2.67f, "missing head fallback");
        point.set(10, 20, 3.5f);
        StickAim.resolveAimPoint(point, 10, 20, 2, true);
        check(point.z == 2.12f, "invalid prone bone stays low");
        StickAim.configure(40, 55, false);
        check(StickAim.aimBone(false) == null, "standard soft assist");
        check(StickAim.aimBone(true) == SkeletonBone.Bip01_Spine1, "standard lock tracks torso");
        point.set(15, 20, 2.7f);
        StickAim.resolveAimPoint(point, 10, 20, 2, false);
        check(point.x == 10 && point.z == 2.48f, "stale bone fallback");
    }

    private static void checkOpeningAim(boolean direct) {
        StickAim.OpeningAim opening = new StickAim.OpeningAim();
        Vector2 axes = new Vector2();
        opening.forward.set(0, -1);
        opening.begin();
        for (int frame = 0; frame < 60; frame++) {
            axes.set(.12f, 0);
            check(opening.advance(axes, .12f, direct, .016f, .12f) == 1, "hold through stick noise");
        }
        check(opening.forward.x == 0 && opening.forward.y == -1, "retain initial facing");
        float height = StickAim.OpeningAim.FIREARM_HEIGHT;
        float dx = IsoUtils.XToScreen(opening.forward.x, opening.forward.y, height, 0);
        float dy = IsoUtils.YToScreen(opening.forward.x, opening.forward.y, height, 0);
        check(dx == 64 && Math.abs(dy + 121.856f) < .01f, "vanilla firearm start in front of player");
        axes.set(1, 0);
        float weight = opening.advance(axes, 1, direct, .016f, .12f);
        check(direct ? weight > 0 && weight < 1 : weight == 0, "handoff to selected stick style");
        axes.set(0, 0);
        for (int i = 0; i < 10; i++) weight = opening.advance(axes, 0, direct, .016f, .12f);
        check(weight == 0, "release does not restart opening");

        opening.begin();
        axes.set(1, 0);
        check(opening.advance(axes, 1, direct, 0, .12f) == 1, "R3 while pointing");
        check(Math.abs(opening.forward.getLength() - 1) < .001f && opening.forward.x > 0
                && opening.forward.x == -opening.forward.y, "one tile toward screen right");
        opening.finish();
        check(opening.advance(axes, 1, direct, .016f, .12f) == 0, "lock cancels opening");

        opening.begin();
        axes.set(0, 1);
        opening.advance(axes, 1, direct, 0, 0);
        check(opening.forward.x > 0 && opening.forward.x == opening.forward.y, "screen down");
        check(opening.advance(axes, 1, direct, .016f, 0) == 0, "no smoothing");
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
        TargetLock lock = new TargetLock();
        check(!lock.canTrim(.8f) && !lock.canTrim(.3f), "selection tilt cannot move lock");
        check(!lock.canTrim(.1f) && lock.canTrim(.3f), "manual correction after centering");
        lock.clear();
        check(!lock.canTrim(.8f), "new lock waits for center again");
        checkAimPoints();
        checkOpeningAim(true);
        checkOpeningAim(false);
        check(!AimHud.draw(), "inactive HUD");
        System.out.println("Knox Stick Aim checks passed");
    }
}
