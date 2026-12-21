package knoxstickaim;

import org.lwjgl.util.vector.Vector3f;
import zombie.Lua.LuaManager.GlobalObject;
import zombie.characters.IsoPlayer;
import zombie.characters.IsoZombie;
import zombie.core.skinnedmodel.model.SkeletonBone;
import zombie.iso.IsoCamera;
import zombie.iso.LosUtil;
import zombie.iso.Vector2;

/** A deliberate L3 lock moves the native reticle and leaves firing to the player. */
final class TargetLock {
    private static final long RELEASE_NS = 1_000_000_000L;
    private static final float RELEASE_TILT = 0.95f;
    private final Vector2 screen = new Vector2();
    private final Vector3f bone = new Vector3f();
    private IsoZombie target;
    private float trimX;
    private float trimY;
    private long fullTiltSince;

    void toggle(IsoPlayer player, float maxRange, int width, int height, Vector2 cursor) {
        if (active()) {
            release("L3 lock off");
            return;
        }
        if (player.getCell() == null) return;
        float radius = Math.max(50, Math.min(160, height * 0.18f));
        float aimDistance = radius * radius;
        double worldDistance = Double.POSITIVE_INFINITY;
        IsoZombie nearCursor = null;
        IsoZombie nearPlayer = null;
        for (IsoZombie zombie : player.getCell().getZombieList()) {
            if (!StickAim.eligible(player, zombie, maxRange) || !project(zombie, width, height, false)) continue;
            float cursorDistance = StickAim.distanceSquared(cursor, screen);
            double distance = player.DistToSquared(zombie);
            if (cursorDistance >= aimDistance && distance >= worldDistance) continue;
            if (!sightLineOpen(player, zombie)) continue;
            if (cursorDistance < aimDistance) {
                nearCursor = zombie;
                aimDistance = cursorDistance;
            }
            if (distance < worldDistance) {
                nearPlayer = zombie;
                worldDistance = distance;
            }
        }
        target = nearCursor != null ? nearCursor : nearPlayer;
        if (active()) System.out.println("[KnoxStickAim] L3 locked target");
    }

    boolean track(IsoPlayer player, float maxRange, int width, int height, Vector2 stick, float magnitude,
                  long now, float seconds, Vector2 reticle) {
        if (!active()) return false;
        if (!StickAim.eligible(player, target, maxRange) || !sightLineOpen(player, target)
                || !project(target, width, height, true)) {
            release("lock lost sight or range");
            return false;
        }
        fullTiltSince = releaseTimer(fullTiltSince, magnitude, now);
        if (fullTiltSince != 0 && now - fullTiltSince >= RELEASE_NS) {
            release("lock released by stick");
            return false;
        }
        if (magnitude > 0.15f) {
            float radius = StickAim.clamp(22 / IsoCamera.cameras[0].zoom, 10, 34);
            trimX = updateTrim(trimX, stick.x, radius, seconds);
            trimY = updateTrim(trimY, stick.y, radius, seconds);
        }
        reticle.set(StickAim.clamp(screen.x + trimX, 0, width - 1),
                    StickAim.clamp(screen.y + trimY, 0, height - 1));
        return true;
    }

    static long releaseTimer(long previous, float magnitude, long now) {
        if (magnitude < RELEASE_TILT) return 0;
        return previous == 0 ? now : previous;
    }

    static float updateTrim(float previous, float axis, float radius, float seconds) {
        return StickAim.clamp(previous + axis * radius * 2 * seconds, -radius, radius);
    }

    private boolean project(IsoZombie zombie, int width, int height, boolean useBone) {
        float x = zombie.getX(), y = zombie.getY(), z = zombie.getZ();
        float aimZ = z + (zombie.isProne() || zombie.isOnFloor() ? 0.12f : 0.48f);
        if (useBone && zombie.hasAnimationPlayer()) {
            var animation = zombie.getAnimationPlayer();
            if (animation != null && animation.isReady() && !animation.isBoneTransformsNeedFirstFrame()) {
                bone.set(Float.NaN, Float.NaN, Float.NaN);
                animation.getBoneWorldPosition(SkeletonBone.Bip01_Spine1, bone);
                if (Math.abs(bone.x - x) <= 1.6f && Math.abs(bone.y - y) <= 1.6f
                        && bone.z > z + 0.02f && bone.z < z + 1.2f) {
                    x = bone.x;
                    y = bone.y;
                    aimZ = bone.z;
                }
            }
        }
        screen.set(GlobalObject.isoToScreenX(0, x, y, aimZ), GlobalObject.isoToScreenY(0, x, y, aimZ));
        return StickAim.onScreen(screen.x, screen.y, width, height);
    }

    private static boolean sightLineOpen(IsoPlayer player, IsoZombie zombie) {
        var from = player.getCurrentSquare();
        var to = zombie.getCurrentSquare();
        if (from == null || to == null || player.getCell() == null) return false;
        var sight = LosUtil.lineClear(player.getCell(), from.getX(), from.getY(), from.getZ(),
                                      to.getX(), to.getY(), to.getZ(), false);
        return sight != LosUtil.TestResults.Blocked && sight != LosUtil.TestResults.ClearThroughClosedDoor;
    }

    boolean active() {
        return target != null;
    }

    void pause() {
        fullTiltSince = 0;
    }

    void clear() {
        target = null;
        trimX = 0;
        trimY = 0;
        fullTiltSince = 0;
    }

    private void release(String reason) {
        clear();
        System.out.println("[KnoxStickAim] " + reason);
    }
}
