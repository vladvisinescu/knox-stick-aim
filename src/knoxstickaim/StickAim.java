package knoxstickaim;

import me.zed_0xff.zombie_buddy.Patch;
import zombie.GameTime;
import zombie.Lua.LuaManager.GlobalObject;
import zombie.characters.CharacterInputMode;
import zombie.characters.IsoPlayer;
import zombie.characters.IsoZombie;
import zombie.characters.component.CharacterInputComponent;
import zombie.input.JoypadManager;
import zombie.inventory.types.HandWeapon;
import zombie.iso.IsoCamera;
import zombie.iso.Vector2;
import zombie.network.GameClient;
import zombie.ui.UIManager;

/** R3 selects a local firearm aiming mode. The game still owns attack input and ballistics. */
@Patch(className = "zombie.input.AimingMode", methodName = "lerpAiming", strictMatch = true)
public final class StickAim {
    private static final float DEADZONE = 0.15f;
    private static final float GRID_STEP = 0.5f;
    private static final float GRID_RELEASE_DISTANCE = 0.27f;
    private static final long RETURN_DELAY_NS = 100_000_000L;
    private static final float RETURN_SECONDS = 0.34f;
    private static final float STEER_SECONDS = 0.04f;
    private static final Vector2 stick = new Vector2();
    private static final Vector2 candidate = new Vector2();
    private static IsoPlayer owner;
    private static CharacterInputComponent ownerInput;
    private static HandWeapon weapon;
    private static IsoZombie assisted;
    private static boolean r3WasDown;
    private static long activatedAt;
    private static long nextScan;
    private static long lastAimUpdate;
    private static float gain = 0.25f;
    private static float assist = 0.55f;
    private static boolean headBias;
    private static float gridX = Float.NaN;
    private static float gridY = Float.NaN;
    private static float gridFloor = Float.NaN;
    private static float aimX = Float.NaN;
    private static float aimY = Float.NaN;
    private static long lastStickMove;

    @Patch.OnExit
    public static void afterNativeAim(@Patch.Argument(0) IsoPlayer player,
                                      @Patch.Argument(7) Vector2 reticle) {
        update(player, reticle);
    }

    @Patch(className = "zombie.characters.component.CharacterInputComponent",
           methodName = "isPrecisionAimKeyDownInternal", strictMatch = true)
    public static final class PrecisionAim {
        @Patch.OnExit
        public static void exit(@Patch.This CharacterInputComponent input,
                                @Patch.Return(readOnly = false) boolean nativeAim) {
            if (StickAim.isArmedFor(input)) nativeAim = true;
        }
    }

    public static boolean isArmedFor(CharacterInputComponent input) {
        return activatedAt != 0 && input == ownerInput && owner != null
                && !owner.isDead() && owner.getVehicle() == null && owner.getPrimaryHandItem() == weapon
                && owner.getInputMode() == CharacterInputMode.GAMEPAD && !GameClient.client
                && !input.isJoypadIgnoreAim() && !input.isJoypadIgnoreAimUntilCentered()
                && !GameTime.isGamePaused() && !UIManager.isModalVisible();
    }

    static void configure(double sensitivity, double attraction, boolean aimNearHead) {
        if (Double.isFinite(sensitivity)) gain = Math.max(0.25f, Math.min(1.0f, (float) sensitivity / 100));
        if (Double.isFinite(attraction)) assist = Math.max(0, Math.min(0.85f, (float) attraction / 100));
        headBias = aimNearHead;
    }

    public static void update(IsoPlayer player, Vector2 reticle) {
        if (player.getIndex() != 0) return;
        if (player != owner) {
            clearMode();
            owner = player;
            r3WasDown = false;
        }
        if (GameClient.client || player.getInputMode() != CharacterInputMode.GAMEPAD || player.isDead()) {
            clearMode();
            r3WasDown = false;
            return;
        }

        CharacterInputComponent input = player.tryGetECSComponent(CharacterInputComponent.class);
        if (input == null || input.getJoypadBind() < 0) {
            clearMode();
            return;
        }
        boolean r3 = JoypadManager.instance.isR3Pressed(input.getJoypadBind());
        boolean pressed = r3 && !r3WasDown;
        r3WasDown = r3;
        if (player.getVehicle() != null || player.getCurrentSquare() == null
                || !(player.getPrimaryHandItem() instanceof HandWeapon gun) || !gun.isRanged()) {
            clearMode();
            return;
        }
        if (weapon != null && weapon != gun) clearMode();
        if (GameTime.isGamePaused() || UIManager.isModalVisible()
                || input.isJoypadIgnoreAim() || input.isJoypadIgnoreAimUntilCentered()) {
            lastAimUpdate = 0;
            assisted = null;
            nextScan = 0;
            return;
        }

        long now = System.nanoTime();
        if (pressed) {
            if (activatedAt != 0) {
                clearMode();
                System.out.println("[KnoxStickAim] R3 aim off");
                return;
            }
            ownerInput = input;
            weapon = gun;
            activatedAt = now;
            System.out.println("[KnoxStickAim] R3 aim on");
        }
        if (activatedAt == 0) return;

        int width = IsoCamera.getScreenWidth(0);
        int height = IsoCamera.getScreenHeight(0);
        if (width <= 0 || height <= 0) return;
        input.getJoypadAimVector(stick);
        float magnitude = (float) Math.hypot(stick.x, stick.y);
        if (!Float.isFinite(magnitude)) return;
        float playerX = player.getX(), playerY = player.getY();
        float floor = (float) Math.floor(player.getZ());
        float aimPlane = floor + 0.48f;
        float originX = GlobalObject.isoToScreenX(0, playerX, playerY, aimPlane);
        float originY = GlobalObject.isoToScreenY(0, playerX, playerY, aimPlane);
        if (!Float.isFinite(originX) || !Float.isFinite(originY)) return;

        radialPosition(reticle, originX, originY, width, height, stick.x, stick.y, magnitude);
        if (assist > 0 && magnitude > 0.22f) {
            updateAssist(player, gun.getMaxRange(), width, height, now, reticle);
        } else {
            assisted = null;
            nextScan = 0;
        }
        placeOnGrid(playerX, playerY, reticle, width, height, floor, aimPlane, magnitude > DEADZONE, now);
        lastAimUpdate = now;
    }

    static void placeOnGrid(float playerX, float playerY, Vector2 reticle, int width, int height,
                            float floor, float plane, boolean movingStick, long now) {
        if (gridFloor != floor) {
            gridFloor = floor;
            gridX = Float.NaN;
            gridY = Float.NaN;
            aimX = Float.NaN;
            aimY = Float.NaN;
            lastStickMove = 0;
        }
        if (movingStick) {
            lastStickMove = now;
            var camera = IsoCamera.cameras[0];
            float screenX = (reticle.x - IsoCamera.getScreenLeft(0)) * camera.zoom;
            float screenY = (reticle.y - IsoCamera.getScreenTop(0)) * camera.zoom;
            float worldX = camera.XToIso(screenX, screenY, plane) - camera.fixJigglyModelsSquareX;
            float worldY = camera.YToIso(screenX, screenY, plane) - camera.fixJigglyModelsSquareY;
            if (!Float.isFinite(worldX) || !Float.isFinite(worldY)) return;
            gridX = steppedCoordinate(worldX, gridX);
            gridY = steppedCoordinate(worldY, gridY);
        } else if (!Float.isFinite(gridX) || now - lastStickMove >= RETURN_DELAY_NS) {
            gridX = steppedCoordinate(playerX, gridX);
            gridY = steppedCoordinate(playerY, gridY);
        }

        if (!projectPoint(reticle, gridX, gridY, plane, width, height)
                && !(movingStick && pickOnscreenNeighbor(reticle, plane, width, height))) {
            // Re-anchor when camera movement carries the selected point out of the viewport.
            gridX = steppedCoordinate(playerX, Float.NaN);
            gridY = steppedCoordinate(playerY, Float.NaN);
            if (!projectPoint(reticle, gridX, gridY, plane, width, height)) return;
        }
        easeTowardGrid(playerX, playerY, reticle, width, height, plane, movingStick, now);
    }

    private static void easeTowardGrid(float playerX, float playerY, Vector2 reticle, int width, int height,
                                      float plane, boolean movingStick, long now) {
        if (!Float.isFinite(aimX) || lastAimUpdate == 0) {
            aimX = gridX;
            aimY = gridY;
            return;
        }
        float previousX = aimX - playerX, previousY = aimY - playerY;
        float nextX = gridX - playerX, nextY = gridY - playerY;
        float nextDistanceSquared = nextX * nextX + nextY * nextY;
        boolean movingInward = nextDistanceSquared < previousX * previousX + previousY * previousY
                && (nextDistanceSquared < 0.25f || previousX * nextX + previousY * nextY >= 0);
        float seconds = (float) Math.min(0.05, (now - lastAimUpdate) / 1e9);
        float response = !movingStick || movingInward ? RETURN_SECONDS : STEER_SECONDS;
        float amount = (float) -Math.expm1(-seconds / response);
        aimX += (gridX - aimX) * amount;
        aimY += (gridY - aimY) * amount;
        if ((Math.abs(gridX - aimX) < 0.012f && Math.abs(gridY - aimY) < 0.012f)
                || !projectPoint(reticle, aimX, aimY, plane, width, height)) {
            aimX = gridX;
            aimY = gridY;
        }
    }

    static float steppedCoordinate(float requested, float previous) {
        if (Float.isFinite(previous) && Math.abs(requested - previous) <= GRID_RELEASE_DISTANCE) return previous;
        return Math.round(requested / GRID_STEP) * GRID_STEP;
    }

    private static boolean projectPoint(Vector2 reticle, float worldX, float worldY, float plane, int width, int height) {
        float x = GlobalObject.isoToScreenX(0, worldX, worldY, plane);
        float y = GlobalObject.isoToScreenY(0, worldX, worldY, plane);
        if (!onScreen(x, y, width, height)) return false;
        reticle.set(x, y);
        return true;
    }

    private static boolean pickOnscreenNeighbor(Vector2 reticle, float plane, int width, int height) {
        float selectedX = gridX;
        float selectedY = gridY;
        float best = Float.POSITIVE_INFINITY;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                float gridNeighborX = gridX + dx * GRID_STEP;
                float gridNeighborY = gridY + dy * GRID_STEP;
                float x = GlobalObject.isoToScreenX(0, gridNeighborX, gridNeighborY, plane);
                float y = GlobalObject.isoToScreenY(0, gridNeighborX, gridNeighborY, plane);
                if (!onScreen(x, y, width, height)) continue;
                float offsetX = x - reticle.x;
                float offsetY = y - reticle.y;
                float distance = offsetX * offsetX + offsetY * offsetY;
                if (distance < best) {
                    selectedX = gridNeighborX;
                    selectedY = gridNeighborY;
                    best = distance;
                }
            }
        }
        if (!Float.isFinite(best)) return false;
        gridX = selectedX;
        gridY = selectedY;
        return projectPoint(reticle, gridX, gridY, plane, width, height);
    }

    private static boolean onScreen(float x, float y, int width, int height) {
        return x >= 0 && x < width && y >= 0 && y < height;
    }

    static void radialPosition(Vector2 reticle, float originX, float originY, int width, int height,
                               float axisX, float axisY, float magnitude) {
        float inset = Math.min(32f, Math.min(width, height) * 0.05f);
        float x = Math.max(inset, Math.min(originX, width - inset));
        float y = Math.max(inset, Math.min(originY, height - inset));
        if (magnitude <= DEADZONE) {
            reticle.set(x, y);
            return;
        }
        float unitX = axisX / magnitude;
        float unitY = axisY / magnitude;
        float limitX = unitX == 0 ? Float.POSITIVE_INFINITY
                : ((unitX > 0 ? width - inset : inset) - x) / unitX;
        float limitY = unitY == 0 ? Float.POSITIVE_INFINITY
                : ((unitY > 0 ? height - inset : inset) - y) / unitY;
        float t = Math.min(1, (magnitude - DEADZONE) / (1 - DEADZONE));
        float distance = Math.min(limitX, limitY) * (float) Math.pow(t, 1.0f / gain);
        reticle.set(x + unitX * distance, y + unitY * distance);
    }

    private static void updateAssist(IsoPlayer player, float maxRange, int width, int height,
                                     long now, Vector2 reticle) {
        float radius = Math.max(18f, Math.min(36f, height * 0.04f));
        float radiusSquared = radius * radius;
        if (now >= nextScan) {
            nextScan = now + 50_000_000L;
            IsoZombie closest = null;
            float best = radiusSquared;
            for (IsoZombie zombie : player.getCell().getZombieList()) {
                if (!eligible(player, zombie, maxRange) || !project(zombie, width, height)) continue;
                float score = distanceSquared(reticle, candidate);
                if (zombie == assisted) score *= 0.92f;
                if (score < best) {
                    closest = zombie;
                    best = score;
                }
            }
            assisted = closest;
        }
        if (assisted == null) return;
        if (!eligible(player, assisted, maxRange) || !project(assisted, width, height)) {
            assisted = null;
            return;
        }
        float squared = distanceSquared(reticle, candidate);
        if (squared >= radiusSquared) {
            assisted = null;
            return;
        }
        float pull = 0.24f * assist * (1f - squared / radiusSquared);
        reticle.set(reticle.x + (candidate.x - reticle.x) * pull,
                    reticle.y + (candidate.y - reticle.y) * pull);
    }

    private static boolean eligible(IsoPlayer player, IsoZombie zombie, float maxRange) {
        var square = zombie.getCurrentSquare();
        return !zombie.isDead() && square != null
                && (int) Math.floor(zombie.getZ()) == (int) Math.floor(player.getZ())
                && player.DistToSquared(zombie) <= (double) maxRange * maxRange
                && square.isCanSee(player.getIndex());
    }

    private static float distanceSquared(Vector2 a, Vector2 b) {
        float x = a.x - b.x;
        float y = a.y - b.y;
        return x * x + y * y;
    }

    private static boolean project(IsoZombie target, int width, int height) {
        float heightBias = target.isProne() || target.isOnFloor() ? 0.12f : (headBias ? 0.67f : 0.48f);
        float z = target.getZ() + heightBias;
        float x = GlobalObject.isoToScreenX(0, target.getX(), target.getY(), z);
        float y = GlobalObject.isoToScreenY(0, target.getX(), target.getY(), z);
        if (!onScreen(x, y, width, height)) return false;
        candidate.set(x, y);
        return true;
    }

    static boolean visible(long now) {
        return lastAimUpdate != 0 && now - lastAimUpdate < 400_000_000L && isArmedFor(ownerInput) && owner.isAiming();
    }

    static boolean targeting() {
        return assisted != null;
    }

    static boolean isOwner(Object player) {
        return player != null && player == owner && activatedAt != 0;
    }

    static long activatedAt() {
        return activatedAt;
    }

    private static void clearMode() {
        weapon = null;
        ownerInput = null;
        assisted = null;
        activatedAt = 0;
        lastAimUpdate = 0;
        nextScan = 0;
        gridFloor = Float.NaN;
    }

    private StickAim() {}
}
