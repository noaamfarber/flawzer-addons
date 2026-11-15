package dev.flawzer.addons.util;

import dev.flawzer.addons.compat.Compat;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Humanized rotations, ported from kittycat's RotationUtils (CC0): an eased turn with an optional overshoot and
 * correction, sub-degree noise, and every step quantized to the mouse-sensitivity GCD. Advanced once per frame by
 * {@code GameRendererMixin}. Only the parts Relic Look uses are kept.
 */
public final class RotationUtils {
    /** Speeds are degrees/second; durations are seconds. */
    public record Profile(float minSpeed, float maxSpeed, float minDuration, float maxDuration, float overshootChance,
                          float minOvershoot, float maxOvershoot, float flickChance, float maxFlick,
                          float microCorrection, float timeout) {
        public Profile withSpeed(float min, float max) {
            return new Profile(min, max, minDuration, maxDuration, overshootChance, minOvershoot, maxOvershoot,
                flickChance, maxFlick, microCorrection, timeout);
        }
    }

    public static final Profile DEFAULT_PROFILE = new Profile(165f, 245f, 0.10f, 0.90f, 0.78f, 0.20f, 1.65f, 0f, 0.05f,
        0.075f, 1.5f);

    private static final float TWO_PI = (float) (Math.PI * 2.0);
    private static final double NANOS_PER_SECOND = 1_000_000_000.0;

    private record MovementKeys(boolean forward, boolean back, boolean left, boolean right) {
    }

    private static final class Rotation {
        float startYaw, startPitch, goalYaw, goalPitch, overYawOffset, overPitchOffset, mainTime, correctionTime;
        float flickCenter, flickWidth, flickYaw, flickPitch, noise, yawPhase, pitchPhase, yawFrequency, pitchFrequency;
        Vec3 worldTarget;
        float targetYawOffset, targetPitchOffset;
        MovementKeys movementKeys;
        long startedAtNanos, timeoutNanos;
        Runnable onComplete, onTimeout;
        float elapsed;

        float duration() {
            return mainTime + correctionTime;
        }
    }

    private static Rotation current;
    private static long lastFrameNanos;

    private RotationUtils() {
    }

    public static boolean isRotating() {
        return current != null;
    }

    /**
     * Rotate from the player's eyes toward a fixed world point. With {@code walk}, the movement keys steer toward the
     * target until the rotation finishes, then go back to what they were.
     */
    public static void lookAt(Vec3 target, Profile profile, boolean walk, float yawOffset, float pitchOffset,
                              Runnable onComplete) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        float[] look = getLook(target, player.getEyePosition(framePartialTick()));
        startRotation(look[0] + yawOffset, look[1] + pitchOffset, target, yawOffset, pitchOffset, walk, profile,
            onComplete, null);
    }

    public static void cancel() {
        restoreMovement(current);
        current = null;
        lastFrameNanos = 0L;
    }

    private static void startRotation(float yaw, float pitch, Vec3 worldTarget, float targetYawOffset,
                                      float targetPitchOffset, boolean walk, Profile profile, Runnable onComplete,
                                      Runnable onTimeout) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        restoreMovement(current);
        current = null;

        float startYaw = player.getYRot();
        float startPitch = player.getXRot();
        float goalYaw = startYaw + Mth.wrapDegrees(yaw - startYaw);
        float goalPitch = Mth.clamp(pitch, -90f, 90f);
        float dy = goalYaw - startYaw;
        float dp = goalPitch - startPitch;
        float distance = (float) Math.hypot(dy, dp);

        if (distance < 0.01f) {
            applyGcd(goalYaw, goalPitch);
            lastFrameNanos = 0L;
            if (onComplete != null) {
                onComplete.run();
            }
            return;
        }

        float duration = Mth.clamp(distance / random(profile.minSpeed(), profile.maxSpeed()), profile.minDuration(),
            profile.maxDuration());
        float overshoot = distance > 3f && ThreadLocalRandom.current().nextFloat() < profile.overshootChance()
            ? random(profile.minOvershoot(), profile.maxOvershoot()) * Mth.clamp(distance / 45f, 0.25f, 1f)
            : 0f;
        float unitYaw = dy / distance;
        float unitPitch = dp / distance;
        float correctionTime = overshoot > 0f ? Math.max(0.065f, duration * random(0.12f, 0.22f)) : 0f;
        boolean hasFlick = distance > 8f && profile.maxFlick() > 0f
            && ThreadLocalRandom.current().nextFloat() < profile.flickChance();
        float flick = hasFlick ? random(profile.maxFlick() * 0.25f, profile.maxFlick()) : 0f;
        float side = ThreadLocalRandom.current().nextBoolean() ? 1f : -1f;

        long now = System.nanoTime();
        Rotation r = new Rotation();
        r.startYaw = startYaw;
        r.startPitch = startPitch;
        r.goalYaw = goalYaw;
        r.goalPitch = goalPitch;
        r.overYawOffset = unitYaw * overshoot;
        r.overPitchOffset = Mth.clamp(goalPitch + unitPitch * overshoot, -90f, 90f) - goalPitch;
        r.mainTime = Math.max(0.035f, duration - correctionTime);
        r.correctionTime = correctionTime;
        r.flickCenter = random(0.34f, 0.72f);
        r.flickWidth = random(0.045f, 0.09f);
        r.flickYaw = -unitPitch * flick * side;
        r.flickPitch = unitYaw * flick * side;
        r.noise = profile.microCorrection() * Mth.clamp(distance / 30f, 0.25f, 1f);
        r.yawPhase = random(0f, TWO_PI);
        r.pitchPhase = random(0f, TWO_PI);
        r.yawFrequency = random(1.7f, 2.8f);
        r.pitchFrequency = random(2.0f, 3.2f);
        r.worldTarget = worldTarget;
        r.targetYawOffset = targetYawOffset;
        r.targetPitchOffset = targetPitchOffset;
        r.movementKeys = walk ? captureMovement() : null;
        r.startedAtNanos = now;
        r.timeoutNanos = (long) (profile.timeout() * NANOS_PER_SECOND);
        r.onComplete = onComplete;
        r.onTimeout = onTimeout;
        current = r;
        lastFrameNanos = now;
        updateMovement(r, player.getYRot());
    }

    /** Renderer hook: advances the active rotation exactly once per rendered frame. */
    public static void onFrame() {
        Minecraft mc = Minecraft.getInstance();
        if (Compat.screen(mc) != null) {
            return;
        }
        Rotation state = current;
        if (state == null) {
            return;
        }
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            cancel();
            return;
        }

        long now = System.nanoTime();
        if (now - state.startedAtNanos >= state.timeoutNanos) {
            restoreMovement(state);
            current = null;
            lastFrameNanos = 0L;
            if (state.onTimeout != null) {
                state.onTimeout.run();
            }
            return;
        }
        if (lastFrameNanos == 0L) {
            lastFrameNanos = now;
            return;
        }
        float frameTime = Mth.clamp((float) ((now - lastFrameNanos) / NANOS_PER_SECOND), 0f, 0.05f);
        lastFrameNanos = now;
        state.elapsed += frameTime;

        // Keep a world-space look target correct while the player is running or otherwise moving.
        if (state.worldTarget != null) {
            float[] look = getLook(state.worldTarget, player.getEyePosition(framePartialTick()));
            state.goalYaw += Mth.wrapDegrees(look[0] + state.targetYawOffset - state.goalYaw);
            state.goalPitch = Mth.clamp(look[1] + state.targetPitchOffset, -90f, 90f);
        }

        if (state.elapsed >= state.duration()) {
            applyGcd(state.goalYaw, state.goalPitch);
            restoreMovement(state);
            current = null;
            lastFrameNanos = 0L;
            if (state.onComplete != null) {
                state.onComplete.run();
            }
            return;
        }

        float totalProgress = Mth.clamp(state.elapsed / state.duration(), 0f, 1f);
        float overYaw = state.goalYaw + state.overYawOffset;
        float overPitch = Mth.clamp(state.goalPitch + state.overPitchOffset, -90f, 90f);
        float baseYaw;
        float basePitch;
        if (state.elapsed < state.mainTime || state.correctionTime == 0f) {
            float p = smootherStep(Mth.clamp(state.elapsed / state.mainTime, 0f, 1f));
            baseYaw = lerp(state.startYaw, overYaw, p);
            basePitch = lerp(state.startPitch, overPitch, p);
        } else {
            float p = smootherStep(Mth.clamp((state.elapsed - state.mainTime) / state.correctionTime, 0f, 1f));
            baseYaw = lerp(overYaw, state.goalYaw, p);
            basePitch = lerp(overPitch, state.goalPitch, p);
        }

        // The pulse creates one quick hand correction; the sine terms create continuous,
        // sub-degree correction that fades to zero at both ends.
        float flick = pulse(totalProgress, state.flickCenter, state.flickWidth);
        float envelope = (float) Math.sin(Math.PI * totalProgress);
        float yawNoise = (float) Math.sin(state.yawPhase + totalProgress * TWO_PI * state.yawFrequency)
            * state.noise * envelope;
        float pitchNoise = (float) Math.sin(state.pitchPhase + totalProgress * TWO_PI * state.pitchFrequency)
            * state.noise * 0.65f * envelope;
        applyGcd(baseYaw + state.flickYaw * flick + yawNoise, basePitch + state.flickPitch * flick + pitchNoise);
        updateMovement(state, player.getYRot());
    }

    /** Quantizes each delta to the same step produced by Minecraft's mouse sensitivity (Kotlin round = half-even, hence rint). */
    public static void applyGcd(float yaw, float pitch) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) {
            return;
        }
        float sensitivity = mc.options.sensitivity().get().floatValue();
        float multiplier = sensitivity * 0.6f + 0.2f;
        float gcd = multiplier * multiplier * multiplier * 1.2f;
        float yawStep = (float) Math.rint(Mth.wrapDegrees(yaw - player.getYRot()) / gcd) * gcd;
        float pitchStep = (float) Math.rint((pitch - player.getXRot()) / gcd) * gcd;
        player.setYRot(player.getYRot() + yawStep);
        player.setXRot(Mth.clamp(player.getXRot() + pitchStep, -90f, 90f));
    }

    /** {yaw, pitch} that looks from {@code origin} at {@code target}. */
    public static float[] getLook(Vec3 target, Vec3 origin) {
        double dx = target.x - origin.x;
        double dy = target.y - origin.y;
        double dz = target.z - origin.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        return new float[]{(float) Math.toDegrees(Math.atan2(-dx, dz)), (float) Math.toDegrees(-Math.atan2(dy, horizontal))};
    }

    private static MovementKeys captureMovement() {
        var o = Minecraft.getInstance().options;
        return new MovementKeys(o.keyUp.isDown(), o.keyDown.isDown(), o.keyLeft.isDown(), o.keyRight.isDown());
    }

    private static void updateMovement(Rotation state, float playerYaw) {
        if (state.movementKeys == null || state.worldTarget == null) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        double dx = state.worldTarget.x - player.getX();
        double dz = state.worldTarget.z - player.getZ();
        if (dx * dx + dz * dz < 0.0001) {
            setMovement(false, false, false, false);
            return;
        }
        float targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        int direction = (int) Math.rint(Mth.wrapDegrees(targetYaw - playerYaw) / 45f);
        setMovement(direction >= -1 && direction <= 1, direction <= -3 || direction >= 3,
            direction >= -3 && direction <= -1, direction >= 1 && direction <= 3);
    }

    private static void restoreMovement(Rotation state) {
        if (state == null || state.movementKeys == null) {
            return;
        }
        MovementKeys keys = state.movementKeys;
        setMovement(keys.forward(), keys.back(), keys.left(), keys.right());
    }

    private static void setMovement(boolean forward, boolean back, boolean left, boolean right) {
        var o = Minecraft.getInstance().options;
        o.keyUp.setDown(forward);
        o.keyDown.setDown(back);
        o.keyLeft.setDown(left);
        o.keyRight.setDown(right);
    }

    private static float framePartialTick() {
        return Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
    }

    private static float smootherStep(float p) {
        return p * p * p * (p * (p * 6f - 15f) + 10f);
    }

    private static float lerp(float a, float b, float p) {
        return a + (b - a) * p;
    }

    private static float pulse(float progress, float center, float width) {
        float distance = Math.abs(progress - center);
        if (distance >= width) {
            return 0f;
        }
        return (float) Math.sin((1f - distance / width) * (Math.PI / 2.0));
    }

    private static float random(float min, float max) {
        return min == max ? min : ThreadLocalRandom.current().nextFloat() * (max - min) + min;
    }
}
