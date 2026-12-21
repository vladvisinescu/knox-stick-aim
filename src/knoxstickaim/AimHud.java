package knoxstickaim;

import me.zed_0xff.zombie_buddy.Exposer;
import me.zed_0xff.zombie_buddy.Patch;
import zombie.core.Core;
import zombie.core.SpriteRenderer;
import zombie.input.AimingReticle;
import zombie.inventory.types.HandWeapon;
import zombie.iso.IsoCamera;
import zombie.iso.sprite.IsoReticle;

/** Draws a high-contrast reticle at the same native position that ballistics reads. */
@Exposer.LuaClass(name = "KnoxStickAim")
public final class AimHud {
    private static final long HIT_DURATION = 165_000_000L;
    private static float size = 1;
    private static float chance;
    private static float penalty;
    private static float spread = 4;
    private static long lastPaint;
    private static long hitAt;
    private static boolean showHit = true;
    private static boolean validTarget;

    public static void configure(double sensitivity, double attraction, boolean headBias,
                                 double scale, boolean hitMarker) {
        StickAim.configure(sensitivity, attraction, headBias);
        if (Double.isFinite(scale)) size = Math.max(0.75f, Math.min(1.75f, (float) scale / 100));
        showHit = hitMarker;
    }

    public static void configureMotion(double outwardMs, double turnMs, double returnMs, double sweepPercent) {
        StickAim.configureMotion(outwardMs, turnMs, returnMs, sweepPercent);
    }

    public static void setDirectMovement(boolean enabled) {
        StickAim.setDirectMovement(enabled);
    }

    public static void onHit(Object attacker, Object weapon) {
        if (showHit && StickAim.isOwner(attacker) && weapon instanceof HandWeapon gun && gun.isRanged()) {
            hitAt = System.nanoTime();
        }
    }

    @Patch(className = "zombie.iso.sprite.IsoReticle", methodName = "render", strictMatch = true)
    public static final class Render {
        @Patch.OnEnter(skipOn = true)
        public static boolean enter(@Patch.This IsoReticle instance) {
            return instance == IsoReticle.getInstance(0) && draw();
        }
    }

    @Patch(className = "zombie.iso.sprite.IsoReticle", methodName = "setChance", strictMatch = true)
    public static final class Chance {
        @Patch.OnExit
        public static void exit(@Patch.This IsoReticle instance, @Patch.Argument(0) int value) {
            if (instance == IsoReticle.getInstance(0)) AimHud.setChance(value);
        }
    }

    @Patch(className = "zombie.iso.sprite.IsoReticle", methodName = "setAimPenalty", strictMatch = true)
    public static final class Penalty {
        @Patch.OnExit
        public static void exit(@Patch.This IsoReticle instance, @Patch.Argument(0) int value) {
            if (instance == IsoReticle.getInstance(0)) AimHud.setPenalty(value);
        }
    }

    @Patch(className = "zombie.iso.sprite.IsoReticle", methodName = "hasTarget", strictMatch = true)
    public static final class Target {
        @Patch.OnExit
        public static void exit(@Patch.This IsoReticle instance, @Patch.Argument(0) boolean value) {
            if (instance == IsoReticle.getInstance(0)) AimHud.setTarget(value);
        }
    }

    public static void setChance(int value) { chance = value; }
    public static void setPenalty(int value) { penalty = value; }
    public static void setTarget(boolean value) { validTarget = value; }

    // Public because ZombieBuddy inlines the advice into a different Java package.
    public static boolean draw() {
        long now = System.nanoTime();
        if (!StickAim.visible(now)) {
            lastPaint = 0;
            return false;
        }
        int x = IsoCamera.getScreenLeft(0) + AimingReticle.getXA(0);
        int y = IsoCamera.getScreenTop(0) + AimingReticle.getYA(0);
        float uncertainty = Core.getInstance().getOptionReticleMode() == 1 ? penalty / 20f : 1 - chance / 100f;
        float targetSpread = 2 + 5 * Math.max(0, Math.min(1, uncertainty));
        if (lastPaint == 0) spread = targetSpread;
        else spread += (targetSpread - spread) * (1 - (float) Math.exp(-14 * Math.min(0.1, (now - lastPaint) / 1e9)));
        lastPaint = now;

        int gap = Math.round((3 + spread) * size);
        int length = Math.max(4, Math.round(7 * size));
        int weight = Math.max(2, Math.round(2 * size));
        tick(x - gap - length, y - weight / 2, length, weight);
        tick(x + gap, y - weight / 2, length, weight);
        tick(x - weight / 2, y - gap - length, weight, length);
        tick(x - weight / 2, y + gap, weight, length);

        int center = Math.max(1, Math.round(2 * size));
        boolean assist = StickAim.targeting();
        boolean locked = StickAim.lockedOn();
        diamond(x, y, center + 2, 0.06f, 0.08f, 0.10f);
        if (validTarget) diamond(x, y, center, 1, 0.61f, 0.28f);
        else if (assist) diamond(x, y, center, 0.47f, 0.94f, 0.88f);
        else diamond(x, y, center, 0.97f, 0.98f, 1);
        if (locked || assist) {
            int corner = gap + length + 2;
            int arm = Math.max(3, Math.round((locked ? 6 : 4) * size));
            float red = locked ? 1 : 0.47f;
            float green = locked ? 0.72f : 0.94f;
            float blue = locked ? 0.30f : 0.88f;
            int outline = locked ? 2 : 1;
            for (int sx = -1; sx <= 1; sx += 2) {
                for (int sy = -1; sy <= 1; sy += 2) {
                    int px = x + sx * corner;
                    int py = y + sy * corner;
                    line(px, py, px - sx * arm, py, red, green, blue, 0.88f, outline);
                    line(px, py, px, py - sy * arm, red, green, blue, 0.88f, outline);
                }
            }
        }
        if (showHit && hitAt >= StickAim.activatedAt() && now - hitAt < HIT_DURATION) {
            float alpha = 1 - (float) (now - hitAt) / HIT_DURATION;
            int inner = Math.max(3, Math.round(4 * size));
            int outer = Math.round(9 * size);
            for (int sx = -1; sx <= 1; sx += 2) {
                for (int sy = -1; sy <= 1; sy += 2) {
                    line(x + sx * inner, y + sy * inner, x + sx * outer, y + sy * outer, 1, 1, 1, alpha, 2);
                }
            }
        }
        return true;
    }

    private static void tick(int x, int y, int width, int height) {
        rect(x - 1, y - 1, width + 2, height + 2, 0.05f, 0.07f, 0.09f, 0.95f);
        rect(x, y, width, height, 0.96f, 0.98f, 1, 0.96f);
    }

    private static void diamond(int x, int y, int radius, float r, float g, float b) {
        for (int row = -radius; row <= radius; row++) {
            int halfWidth = radius - Math.abs(row);
            rect(x - halfWidth, y + row, 2 * halfWidth + 1, 1, r, g, b, 1);
        }
    }

    private static void rect(int x, int y, int width, int height, float r, float g, float b, float alpha) {
        SpriteRenderer.instance.renderi(null, x, y, width, height, r, g, b, alpha, null);
    }

    private static void line(int x, int y, int endX, int endY, float r, float g, float b, float alpha, int weight) {
        SpriteRenderer.instance.renderline(null, x, y, endX, endY, r, g, b, alpha, weight);
    }

    private AimHud() {}
}
