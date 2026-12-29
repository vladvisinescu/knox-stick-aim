package knoxstickaim;

import me.zed_0xff.zombie_buddy.Patch;
import org.lwjgl.util.vector.Vector3f;
import zombie.GameTime;
import zombie.Lua.LuaManager.GlobalObject;
import zombie.characters.CharacterInputMode;
import zombie.characters.CharacterJoypadButtonBinding;
import zombie.characters.IsoPlayer;
import zombie.characters.IsoZombie;
import zombie.characters.component.CharacterInputComponent;
import zombie.core.skinnedmodel.model.SkeletonBone;
import zombie.input.JoypadManager;
import zombie.input.JoypadButton;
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
    private static final float TURN_COSINE = 0.7071068f;
    private static final Vector2 stick = new Vector2();
    private static final Vector2 candidate = new Vector2();
    private static final Vector3f bone = new Vector3f();
    private static final Vector2 lastReticle = new Vector2();
    private static final OpeningAim opening = new OpeningAim();
    private static final TargetLock targetLock = new TargetLock();
    private static IsoPlayer owner;
    private static CharacterInputComponent ownerInput;
    private static HandWeapon weapon;
    private static IsoZombie assisted;
    private static boolean r3WasDown;
    private static boolean l3WasDown;
    private static long activatedAt;
    private static long nextScan;
    private static long lastAimUpdate;
    private static float gain = 0.25f;
    private static float outwardSeconds = 0.12f;
    private static float turnSeconds = 0.23f;
    private static float returnSeconds = 0.34f;
    private static float sweepHeightsPerSecond = 0.85f;
    private static boolean directMovement = true;
    private static float directTravel;
    private static float directVelocity;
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

    @Patch(className = "zombie.characters.component.CharacterInputComponent",
           methodName = "isCrouchButtonDown", strictMatch = true)
    public static final class CrouchInput {
        @Patch.OnExit
        public static void exit(@Patch.This CharacterInputComponent input,
                                @Patch.Return(readOnly = false) boolean crouchDown) {
            if (crouchDown && StickAim.consumesCrouch(input)) crouchDown = false;
        }
    }

    public static boolean consumesCrouch(CharacterInputComponent input) {
        return isArmedFor(input) && CharacterJoypadButtonBinding.Crouch.containsBinding(JoypadButton.LeftStick)
                && JoypadManager.instance.isL3Pressed(input.getJoypadBind());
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

    static void configureMotion(double outwardMs, double turnMs, double returnMs, double sweepPercent) {
        if (Double.isFinite(outwardMs)) outwardSeconds = clamp((float) outwardMs, 0, 400) / 1000;
        if (Double.isFinite(turnMs)) turnSeconds = clamp((float) turnMs, 50, 600) / 1000;
        if (Double.isFinite(returnMs)) returnSeconds = clamp((float) returnMs, 100, 900) / 1000;
        if (Double.isFinite(sweepPercent)) sweepHeightsPerSecond = clamp((float) sweepPercent, 30, 250) / 100;
    }

    static void setDirectMovement(boolean enabled) {
        if (directMovement == enabled) return;
        directMovement = enabled;
        directTravel = 0;
        directVelocity = 0;
        gridFloor = Float.NaN;
        lastAimUpdate = 0;
        assisted = null;
        nextScan = 0;
    }

    public static void update(IsoPlayer player, Vector2 reticle) {
        if (player.getIndex() != 0) return;
        if (player != owner) {
            clearMode();
            owner = player;
            r3WasDown = false;
            l3WasDown = false;
        }
        if (GameClient.client || player.getInputMode() != CharacterInputMode.GAMEPAD || player.isDead()) {
            clearMode();
            r3WasDown = false;
            l3WasDown = false;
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
        boolean l3 = JoypadManager.instance.isL3Pressed(input.getJoypadBind());
        boolean lockPressed = l3 && !l3WasDown;
        l3WasDown = l3;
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
            targetLock.pause();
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
            player.getAnimForwardDirection(opening.forward);
            opening.begin();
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
        float playerZ = player.getZ();
        float floor = (float) Math.floor(playerZ);
        float aimPlane = floor + 0.48f;
        float anchorZ = directMovement ? playerZ : aimPlane;
        float originX = GlobalObject.isoToScreenX(0, playerX, playerY, anchorZ);
        float originY = GlobalObject.isoToScreenY(0, playerX, playerY, anchorZ);
        if (!Float.isFinite(originX) || !Float.isFinite(originY)) return;

        float seconds = lastAimUpdate == 0 ? 0 : clamp((now - lastAimUpdate) / 1e9f, 0, 0.05f);
        float weight = opening.advance(stick, magnitude, directMovement, seconds, outwardSeconds);
        boolean starting = weight > 0 && projectPoint(candidate, playerX + opening.forward.x,
                playerY + opening.forward.y, playerZ + OpeningAim.FIREARM_HEIGHT, width, height);
        if (directMovement) {
            if (starting) {
                originX += (candidate.x - originX) * weight;
                originY += (candidate.y - originY) * weight;
            }
            float travel = advanceOutwardTravel(stickTravel(magnitude), seconds);
            radialAtTravel(reticle, originX, originY, width, height, stick.x, stick.y, magnitude, travel);
        } else if (starting) {
            reticle.set(candidate.x, candidate.y);
            alignGridToReticle(reticle, floor, aimPlane, now);
        } else {
            radialPosition(reticle, originX, originY, width, height, stick.x, stick.y, magnitude);
        }
        float maxRange = gun.getMaxRange(player);
        if (lockPressed) {
            targetLock.toggle(player, maxRange, width, height, lastAimUpdate == 0 ? reticle : lastReticle);
        }
        if (targetLock.track(player, maxRange, width, height, stick, magnitude, now, seconds, reticle)) {
            opening.finish();
            assisted = null;
            nextScan = 0;
            if (!directMovement) alignGridToReticle(reticle, floor, aimPlane, now);
            rememberReticle(reticle, now);
            return;
        }
        if (assist > 0 && magnitude > 0.22f) {
            updateAssist(player, maxRange, width, height, now, reticle);
        } else {
            assisted = null;
            nextScan = 0;
        }
        if (!directMovement && !starting) {
            placeOnGrid(playerX, playerY, reticle, width, height, floor, aimPlane, magnitude > DEADZONE, now);
        }
        rememberReticle(reticle, now);
    }

    private static void rememberReticle(Vector2 reticle, long now) {
        lastReticle.set(reticle.x, reticle.y);
        lastAimUpdate = now;
    }

    private static void alignGridToReticle(Vector2 reticle, float floor, float plane, long now) {
        screenToWorld(reticle, plane, candidate);
        if (!Float.isFinite(candidate.x) || !Float.isFinite(candidate.y)) return;
        gridFloor = floor;
        aimX = candidate.x;
        aimY = candidate.y;
        gridX = steppedCoordinate(aimX, Float.NaN);
        gridY = steppedCoordinate(aimY, Float.NaN);
        lastStickMove = now;
    }

    private static void screenToWorld(Vector2 screen, float plane, Vector2 world) {
        var camera = IsoCamera.cameras[0];
        float screenX = (screen.x - IsoCamera.getScreenLeft(0)) * camera.zoom;
        float screenY = (screen.y - IsoCamera.getScreenTop(0)) * camera.zoom;
        world.set(camera.XToIso(screenX, screenY, plane) - camera.fixJigglyModelsSquareX,
                  camera.YToIso(screenX, screenY, plane) - camera.fixJigglyModelsSquareY);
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
            screenToWorld(reticle, plane, candidate);
            if (!Float.isFinite(candidate.x) || !Float.isFinite(candidate.y)) return;
            gridX = steppedCoordinate(candidate.x, gridX);
            gridY = steppedCoordinate(candidate.y, gridY);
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
        if (!Float.isFinite(aimX)) {
            aimX = steppedCoordinate(playerX, Float.NaN);
            aimY = steppedCoordinate(playerY, Float.NaN);
        }
        float previousX = aimX - playerX, previousY = aimY - playerY;
        float nextX = gridX - playerX, nextY = gridY - playerY;
        float previousDistanceSquared = previousX * previousX + previousY * previousY;
        float nextDistanceSquared = nextX * nextX + nextY * nextY;
        boolean turning = previousDistanceSquared > 0.25f && nextDistanceSquared > 0.25f
                && previousX * nextX + previousY * nextY
                    < TURN_COSINE * Math.sqrt(previousDistanceSquared * nextDistanceSquared);
        float response = outwardSeconds;
        if (!movingStick) response = returnSeconds;
        else if (turning) response = turnSeconds;
        else if (nextDistanceSquared < previousDistanceSquared) response = returnSeconds;

        float seconds = lastAimUpdate == 0 ? 0 : clamp((now - lastAimUpdate) / 1e9f, 0, 0.05f);
        float amount = response == 0 ? (seconds > 0 ? 1 : 0) : (float) -Math.expm1(-seconds / response);
        float screenX = GlobalObject.isoToScreenX(0, aimX, aimY, plane);
        float screenY = GlobalObject.isoToScreenY(0, aimX, aimY, plane);
        float deltaX = reticle.x - screenX, deltaY = reticle.y - screenY;
        double remainingPixels = Math.hypot(deltaX, deltaY);
        if (remainingPixels > 0) {
            float travelLimit = height * sweepHeightsPerSecond * seconds;
            amount = Math.min(amount, (float) (travelLimit / remainingPixels));
        }
        aimX += (gridX - aimX) * amount;
        aimY += (gridY - aimY) * amount;
        reticle.set(clamp(screenX + deltaX * amount, 0, width - 1),
                    clamp(screenY + deltaY * amount, 0, height - 1));
    }

    static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(value, max));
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

    static boolean onScreen(float x, float y, int width, int height) {
        return x >= 0 && x < width && y >= 0 && y < height;
    }

    /** Match vanilla's one-tile firearm start, then hand control to the normal stick mapping. */
    static final class OpeningAim {
        static final float FIREARM_HEIGHT = 0.468f;
        final Vector2 forward = new Vector2();
        private boolean first;
        private boolean steering;
        private float weight;

        void begin() {
            first = true;
            steering = false;
            weight = 1;
        }

        float advance(Vector2 axes, float magnitude, boolean direct, float seconds, float ramp) {
            if (weight == 0) return 0;
            if (magnitude > DEADZONE) {
                if (first) {
                    // Convert an already tilted stick from the 2:1 isometric screen to world space.
                    forward.set(2 * axes.y + axes.x, 2 * axes.y - axes.x);
                    forward.normalize();
                }
                steering = true;
            }
            if (steering && !first) {
                // Stepped already eases from the seeded grid position.
                weight = direct && ramp > 0 ? Math.max(0, weight - seconds / ramp) : 0;
            }
            first = false;
            return weight;
        }

        void finish() {
            weight = 0;
        }
    }

    static void radialPosition(Vector2 reticle, float originX, float originY, int width, int height,
                               float axisX, float axisY, float magnitude) {
        radialAtTravel(reticle, originX, originY, width, height, axisX, axisY, magnitude, stickTravel(magnitude));
    }

    static float stickTravel(float magnitude) {
        float travel = clamp((magnitude - DEADZONE) / (1 - DEADZONE), 0, 1);
        return (float) Math.pow(travel, 1.0f / gain);
    }

    static float advanceOutwardTravel(float goal, float seconds) {
        if (outwardSeconds == 0 || goal <= directTravel) {
            directTravel = goal;
            directVelocity = 0;
            return directTravel;
        }
        // A critically damped radius ramps up without overshoot. Bearing still follows the stick.
        float rate = 3.9f / outwardSeconds;
        float offset = directTravel - goal;
        float impulse = (directVelocity + rate * offset) * seconds;
        float damping = (float) Math.exp(-rate * seconds);
        directTravel = clamp(goal + (offset + impulse) * damping, directTravel, goal);
        directVelocity = directTravel < goal ? Math.max(0, (directVelocity - rate * impulse) * damping) : 0;
        return directTravel;
    }

    private static void radialAtTravel(Vector2 reticle, float originX, float originY, int width, int height,
                                       float axisX, float axisY, float magnitude, float travel) {
        float inset = Math.min(32f, Math.min(width, height) * 0.05f);
        float x = Math.max(inset, Math.min(originX, width - inset));
        float y = Math.max(inset, Math.min(originY, height - inset));
        if (travel <= 0 || magnitude <= DEADZONE) {
            reticle.set(x, y);
            return;
        }
        float unitX = axisX / magnitude;
        float unitY = axisY / magnitude;
        float limitX = unitX == 0 ? Float.POSITIVE_INFINITY
                : ((unitX > 0 ? width - inset : inset) - x) / unitX;
        float limitY = unitY == 0 ? Float.POSITIVE_INFINITY
                : ((unitY > 0 ? height - inset : inset) - y) / unitY;
        float distance = Math.min(limitX, limitY) * travel;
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
                if (!eligible(player, zombie, maxRange) || !projectTarget(zombie, candidate, width, height, false)) continue;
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
        if (!eligible(player, assisted, maxRange) || !projectTarget(assisted, candidate, width, height, false)) {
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

    static boolean eligible(IsoPlayer player, IsoZombie zombie, float maxRange) {
        var square = zombie.getCurrentSquare();
        return !zombie.isDead() && square != null
                && (int) Math.floor(zombie.getZ()) == (int) Math.floor(player.getZ())
                && player.DistToSquared(zombie) <= (double) maxRange * maxRange
                && square.isCanSee(player.getIndex());
    }

    static float distanceSquared(Vector2 a, Vector2 b) {
        float x = a.x - b.x;
        float y = a.y - b.y;
        return x * x + y * y;
    }

    static SkeletonBone aimBone(boolean locked) {
        if (headBias) return SkeletonBone.Bip01_Head;
        return locked ? SkeletonBone.Bip01_Spine1 : null;
    }

    static void resolveAimPoint(Vector3f point, float x, float y, float z, boolean down) {
        if (Math.abs(point.x - x) <= 1.6f && Math.abs(point.y - y) <= 1.6f
                && point.z > z + 0.02f && point.z < z + 1.2f) return;
        point.set(x, y, z + (down ? 0.12f : headBias ? 0.67f : 0.48f));
    }

    // Use the same animated head for candidate scoring, soft assist and L3 tracking.
    static boolean projectTarget(IsoZombie target, Vector2 screen, int width, int height, boolean locked) {
        SkeletonBone joint = aimBone(locked);
        bone.set(Float.NaN, Float.NaN, Float.NaN);
        if (joint != null && target.hasAnimationPlayer()) {
            var animation = target.getAnimationPlayer();
            if (animation != null && animation.isReady() && !animation.isBoneTransformsNeedFirstFrame()) {
                animation.getBoneWorldPosition(joint, bone);
            }
        }
        resolveAimPoint(bone, target.getX(), target.getY(), target.getZ(), target.isProne() || target.isOnFloor());
        screen.set(GlobalObject.isoToScreenX(0, bone.x, bone.y, bone.z),
                   GlobalObject.isoToScreenY(0, bone.x, bone.y, bone.z));
        return onScreen(screen.x, screen.y, width, height);
    }

    static boolean visible(long now) {
        return lastAimUpdate != 0 && now - lastAimUpdate < 400_000_000L && isArmedFor(ownerInput) && owner.isAiming();
    }

    static boolean targeting() {
        return assisted != null;
    }

    static boolean lockedOn() {
        return targetLock.active();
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
        targetLock.clear();
        opening.finish();
        directTravel = 0;
        directVelocity = 0;
        activatedAt = 0;
        lastAimUpdate = 0;
        nextScan = 0;
        gridFloor = Float.NaN;
    }

    private StickAim() {}
}
