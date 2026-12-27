package dev.mcvoice.client.audio;

import java.util.Arrays;

/** Short interaural delay and directional tone cues for 48 kHz voice. One instance per stream. */
final class BinauralFilter {
    private final short[] history = new short[32];
    private int cursor;
    private double low, farLow, delay, tone, shadow;
    private double targetTone, targetShadow;
    private boolean active;
    double pan, front;

    void reset() {
        if (!active) return;
        Arrays.fill(history, (short) 0);
        low = farLow = 0;
        active = false;
    }

    void aim(double dx, double dy, double dz, double distance, float yaw, float pitch) {
        double elevation = 0;
        pan = 0;
        front = 1;
        if (distance > 0 && Float.isFinite(yaw) && Float.isFinite(pitch)) {
            double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
            double sy = Math.sin(y), cy = Math.cos(y), sp = Math.sin(p), cp = Math.cos(p);
            // Fade direction near coincident positions to avoid flipping ears at a crossing.
            double scale = 1 / Math.max(distance, 0.5);
            double forward = (dz * cy - dx * sy) * scale;
            pan = -(dx * cy + dz * sy) * scale;
            front = forward * cp - dy * scale * sp;
            elevation = forward * sp + dy * scale * cp;
        }
        // A gentle high shelf distinguishes above/below and softens rear sources.
        targetTone = 1 + 0.22 * elevation + 0.35 * Math.min(front, 0);
        targetShadow = 0.55 * Math.abs(pan);
        if (!active) {
            delay = 30 * pan;
            tone = targetTone;
            shadow = targetShadow;
            active = true;
        }
    }

    double mix(short[] pcm, int[] mix, double left, double right, double endLeft, double endRight) {
        double energy = 0;
        // Interpolate across frames as the listener turns. Maximum delay is 0.625 ms.
        double step = (30 * pan - delay) / pcm.length;
        double toneStep = (targetTone - tone) / pcm.length;
        double shadowStep = (targetShadow - shadow) / pcm.length;
        double dl = (endLeft - left) / pcm.length, dr = (endRight - right) / pcm.length;
        for (int i = 0; i < pcm.length; i++) {
            double sample = pcm[i];
            energy += sample * sample;
            history[cursor] = pcm[i];
            double lag = Math.abs(delay);
            int whole = (int) lag;
            int index = (cursor - whole) & 31;
            double far = history[index] + (lag - whole) * (history[(index - 1) & 31] - history[index]);
            cursor = (cursor + 1) & 31;

            low += 0.32 * (sample - low);
            double near = low + tone * (sample - low);
            // Apply the same shelf to the delayed signal using its own low-pass state.
            farLow += 0.32 * (far - farLow);
            far = farLow + tone * (1 - shadow) * (far - farLow);
            mix[2 * i] += (int) (left * (delay > 0 ? far : near));
            mix[2 * i + 1] += (int) (right * (delay < 0 ? far : near));
            delay += step;
            tone += toneStep;
            shadow += shadowStep;
            left += dl;
            right += dr;
        }
        delay = 30 * pan;
        tone = targetTone;
        shadow = targetShadow;
        return energy;
    }
}
