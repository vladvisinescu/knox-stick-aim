package knoxstickaim;

import zombie.characters.IsoPlayer;
import zombie.characters.IsoZombie;
import zombie.iso.IsoCamera;
import zombie.iso.LosUtil;
import zombie.iso.Vector2;

/** A deliberate L3 lock moves the native reticle and leaves firing to the player. */
final class TargetLock {
    private static final long RELEASE_NS = 1_000_000_000L;
    private static final float RELEASE_TILT = 0.95f;
    private final Vector2 screen = new Vector2();
    private IsoZombie target;
    private boolean trimReady;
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
            if (!StickAim.eligible(player, zombie, maxRange)
                    || !StickAim.projectTarget(zombie, screen, width, height, false)) continue;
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
                || !StickAim.projectTarget(target, screen, width, height, true)) {
            release("lock lost sight or range");
            return false;
        }
        fullTiltSince = releaseTimer(fullTiltSince, magnitude, now);
        if (fullTiltSince != 0 && now - fullTiltSince >= RELEASE_NS) {
            release("lock released by stick");
            return false;
        }
        if (canTrim(magnitude)) {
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

    boolean canTrim(float magnitude) {
        // The stick used to select a zombie may still be held when L3 is pressed.
        if (magnitude <= 0.15f) {
            trimReady = true;
            return false;
        }
        return trimReady;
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
        trimReady = false;
        trimX = 0;
        trimY = 0;
        fullTiltSince = 0;
    }

    private void release(String reason) {
        clear();
        System.out.println("[KnoxStickAim] " + reason);
    }
}
