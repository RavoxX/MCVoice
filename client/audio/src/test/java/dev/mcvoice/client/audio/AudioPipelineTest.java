package dev.mcvoice.client.audio;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.mcvoice.client.proximity.PlaybackDecision;
import dev.mcvoice.client.proximity.PlaybackValidator;
import dev.mcvoice.client.proximity.TrackedPlayer;
import dev.mcvoice.client.proximity.WorldSnapshot;

class AudioPipelineTest {
    static short[] sine(double freq, int amp, int offset) {
        short[] s = new short[OpusCodec.FRAME_SAMPLES];
        for (int i = 0; i < s.length; i++) {
            s[i] = (short) (Math.sin(2 * Math.PI * freq * (i + offset) / 48000.0) * amp);
        }
        return s;
    }

    static double rms(short[] s, int stride, int start) {
        double sum = 0;
        int n = 0;
        for (int i = start; i < s.length; i += stride) {
            sum += (double) s[i] * s[i];
            n++;
        }
        return Math.sqrt(sum / n);
    }

    @Test
    void opusRoundTripPreservesSignal() {
        OpusCodec.Encoder enc = new OpusCodec.Encoder(32000);
        OpusCodec.Decoder dec = new OpusCodec.Decoder();
        byte[] pkt = new byte[1000];
        short[] out = new short[960];
        double inRms = 0, outRms = 0;
        for (int f = 0; f < 25; f++) {
            short[] in = sine(440, 10000, f * 960);
            int n = enc.encode(in, pkt);
            assertTrue(n > 0 && n < 400, "packet size " + n);
            dec.decode(pkt, 0, n, out);
            if (f > 5) {
                inRms += rms(in, 1, 0);
                outRms += rms(out, 1, 0);
            }
        }
        assertTrue(outRms > inRms * 0.5 && outRms < inRms * 1.5, "decoded energy " + outRms + " vs " + inRms);
        assertEquals(960, dec.decode(null, 0, 0, out), "packet loss concealment produces a full frame");
    }

    @Test
    void panningFollowsListenerOrientation() {
        // listener at origin facing south (+Z, yaw 0): east (+X) is on the LEFT
        assertTrue(Spatializer.pan(0, 0, 0f, 10, 0) < -0.9);
        assertTrue(Spatializer.pan(0, 0, 0f, -10, 0) > 0.9);
        // facing west (yaw 90): north (-Z) is on the right
        assertTrue(Spatializer.pan(0, 0, 90f, 0, -10) > 0.9);
        assertTrue(Math.abs(Spatializer.pan(0, 0, 0f, 0, 10)) < 1e-9, "straight ahead is centered");
        assertTrue(Spatializer.facing(0, 0, 0f, 0, -10) < -0.9, "behind");
    }

    @Test
    void attenuationIsSmoothAndZeroAtRange() {
        assertEquals(1.0, Spatializer.attenuation(1, 48), 1e-9);
        assertEquals(0.0, Spatializer.attenuation(48, 48), 1e-9);
        double prev = 1;
        for (double d = 2; d <= 48; d += 0.5) {
            double a = Spatializer.attenuation(d, 48);
            assertTrue(a <= prev + 1e-12 && prev - a < 0.05, "monotonic without jumps at " + d);
            prev = a;
        }
    }

    static final UUID LOCAL = UUID.randomUUID();
    static final UUID SPEAKER = UUID.randomUUID();

    static WorldSnapshot snapWith(boolean tracked, double x) {
        Map<UUID, TrackedPlayer> m = new HashMap<UUID, TrackedPlayer>();
        if (tracked) {
            m.put(SPEAKER, new TrackedPlayer(SPEAKER, "s", "minecraft:overworld", x, 64, 0));
        }
        return new WorldSnapshot(true, 1, "minecraft:overworld", LOCAL, 0, 64, 0, 0f, 0f, m, 0);
    }

    static final SpatialMixer.Validator VALIDATOR = new SpatialMixer.Validator() {
        @Override
        public PlaybackDecision check(WorldSnapshot s, UUID speaker, int mode) {
            return PlaybackValidator.check(s, speaker, PlaybackValidator.NO_EPOCH, mode, 48, 8, null, false);
        }
    };

    static final SpatialMixer.Settings SETTINGS = new SpatialMixer.Settings() {
        public double masterVolume() { return 1; }
        public double volumeOf(UUID u) { return 1; }
        public double range(int mode) { return mode == 1 ? 8 : 48; }
    };

    double mixEnergy(boolean tracked, double x) {
        SpatialMixer mixer = new SpatialMixer();
        OpusCodec.Encoder enc = new OpusCodec.Encoder(32000);
        byte[] pkt = new byte[1000];
        double energy = 0;
        for (int f = 0; f < 20; f++) {
            int n = enc.encode(sine(300, 12000, f * 960), pkt);
            mixer.enqueue(SPEAKER, 1, f, 0, 0, pkt, 0, n, f * 20L);
            short[] out = mixer.mixFrame(snapWith(tracked, x), VALIDATOR, SETTINGS, f * 20L);
            energy += rms(out, 1, 0);
        }
        return energy;
    }

    @Test
    void mixerPlaysOnlyLocallyTrackedSpeakers() {
        assertTrue(mixEnergy(true, 5) > 1000, "tracked speaker nearby is audible");
        assertEquals(0.0, mixEnergy(false, 5), 1e-9, "untracked speaker is silent");
        assertEquals(0.0, mixEnergy(true, 60), 1e-9, "speaker out of range is silent");
    }

    @Test
    void speakingIndicatorFollowsPlaybackAndClearsWithStream() {
        SpatialMixer mixer = new SpatialMixer();
        OpusCodec.Encoder enc = new OpusCodec.Encoder(32000);
        byte[] pkt = new byte[1000];
        assertFalse(mixer.isTalking(SPEAKER));
        for (int f = 0; f < 20; f++) {
            int n = enc.encode(sine(300, 12000, f * 960), pkt);
            mixer.enqueue(SPEAKER, 1, f, 0, 0, pkt, 0, n, f * 20L);
            mixer.mixFrame(snapWith(true, 5), VALIDATOR, SETTINGS, f * 20L);
        }
        assertTrue(mixer.isTalking(SPEAKER));
        assertFalse(mixer.isTalking(UUID.randomUUID()));
        mixer.mixFrame(snapWith(false, 5), VALIDATOR, SETTINGS, 400);
        assertFalse(mixer.isTalking(SPEAKER), "untracked speakers must lose the indicator");
        mixer.flush(SPEAKER);
        assertFalse(mixer.isTalking(SPEAKER), "transport changes clear the indicator immediately");
        mixer.clear();
        assertFalse(mixer.isTalking(SPEAKER), "world changes clear the indicator");
    }

    /** Regression: a new stream must survive its silent prebuffer polls (was reaped as "idle"). */
    @Test
    void newStreamSurvivesPrebuffering() {
        SpatialMixer mixer = new SpatialMixer();
        OpusCodec.Encoder enc = new OpusCodec.Encoder(32000);
        byte[] pkt = new byte[1000];
        long now = System.currentTimeMillis();
        double energy = 0;
        for (int f = 0; f < 20; f++) {
            int n = enc.encode(sine(300, 12000, f * 960), pkt);
            // mix before and after each enqueue, like the real playback thread racing the network thread
            energy += rms(mixer.mixFrame(snapWith(true, 5), VALIDATOR, SETTINGS, now + f * 20L), 1, 0);
            mixer.enqueueExtended(SPEAKER, f, 0, 0, pkt, 0, n, now + f * 20L);
        }
        assertTrue(energy > 1000, "stream must play after prebuffering");
    }

    @Test
    void stereoPositioningInMixer() {
        SpatialMixer mixer = new SpatialMixer();
        OpusCodec.Encoder enc = new OpusCodec.Encoder(32000);
        byte[] pkt = new byte[1000];
        double left = 0, right = 0;
        for (int f = 0; f < 20; f++) {
            int n = enc.encode(sine(300, 12000, f * 960), pkt);
            mixer.enqueue(SPEAKER, 1, f, 0, 0, pkt, 0, n, f * 20L);
            short[] out = mixer.mixFrame(snapWith(true, 10), VALIDATOR, SETTINGS, f * 20L); // east of a south-facing listener
            left += rms(out, 2, 0);
            right += rms(out, 2, 1);
        }
        assertTrue(left > right * 3, "source on the left: L=" + left + " R=" + right);
    }

    @Test
    void earDelayAndResetAcrossFrames() {
        BinauralFilter filter = new BinauralFilter();
        short[] impulse = new short[960];
        impulse[959] = 10000;
        filter.aim(1, 0, 0, 1, 0, 0);
        int[] first = new int[1920];
        filter.mix(impulse, first, 1, 1, 1, 1);
        assertEquals(10000, first[1918]);
        assertEquals(0, first[1919]);
        int[] next = new int[1920];
        filter.mix(new short[960], next, 1, 1, 1, 1);
        assertEquals(0, next[57]);
        assertTrue(next[59] > 0);
        filter.mix(impulse, first, 1, 1, 1, 1);
        filter.reset();
        filter.aim(1, 0, 0, 1, 0, 0);
        int[] silent = new int[1920];
        filter.mix(new short[960], silent, 1, 1, 1, 1);
        assertArrayEquals(new int[1920], silent);
    }

    private int onset(double y, double z, float pitch) {
        BinauralFilter filter = new BinauralFilter();
        filter.aim(0, y, z, 1, 0, pitch);
        short[] impulse = new short[960];
        impulse[0] = 10000;
        int[] samples = new int[1920];
        filter.mix(impulse, samples, 1, 1, 1, 1);
        assertEquals(samples[0], samples[1]);
        return samples[0];
    }

    @Test
    void elevationAndRearCuesFollowHeadPitch() {
        int front = onset(0, 1, 0);
        assertTrue(onset(1, 0, 0) > front);
        assertTrue(onset(-1, 0, 0) < front);
        assertTrue(onset(0, -1, 0) < front);
        assertEquals(front, onset(1, 0, -90));
        assertEquals(front, onset(-1, 0, 90));
    }

    @Test
    void disablingSpatialAudioCentersSvcWithoutBypassingRangeOrTracking() {
        SpatialMixer mixer = new SpatialMixer();
        SpatialMixer.Settings flat = new SpatialMixer.Settings() {
            public boolean spatialAudio() { return false; }
            public double masterVolume() { return 1; }
            public double volumeOf(UUID u) { return 1; }
            public double range(int mode) { return 8; }
        };
        OpusCodec.Encoder enc = new OpusCodec.Encoder(32000);
        byte[] pkt = new byte[1000];
        double near = 0, far = 0;
        for (int f = 0; f < 32; f++) {
            int n = enc.encode(sine(300, 12000, f * 960), pkt);
            mixer.enqueueExtended(SPEAKER, f, 1, 0, pkt, 0, n, f * 20L);
            short[] out = mixer.mixFrame(snapWith(f != 31, f < 18 ? 2 : f < 30 ? 7 : f == 30 ? 9 : 2),
                VALIDATOR, f < 10 ? SETTINGS : flat, f * 20L);
            if (f == 9) assertTrue(rms(out, 2, 0) > 3 * rms(out, 2, 1));
            if (f < 10) continue;
            for (int i = 0; i < out.length; i += 2) assertEquals(out[i], out[i + 1]);
            if (f == 16) near = rms(out, 2, 0);
            if (f == 28) far = rms(out, 2, 0);
            if (f >= 30) assertEquals(0, rms(out, 1, 0));
        }
        assertTrue(far > 0 && near > 3 * far);
    }

    @Test
    void groupsStayCenteredEvenWithSpatialAudioAndNoTrackedEntity() {
        SpatialMixer mixer = new SpatialMixer();
        OpusCodec.Encoder enc = new OpusCodec.Encoder(32000);
        byte[] pkt = new byte[1000];
        double energy = 0;
        for (int f = 0; f < 14; f++) {
            int n = enc.encode(sine(300, 12000, f * 960), pkt);
            mixer.enqueue(SPEAKER, 1, f, PlaybackValidator.MODE_GROUP, 0, pkt, 0, n, f * 20L);
            short[] out = mixer.mixFrame(snapWith(false, 0), (world, id, mode) -> {
                assertEquals(PlaybackValidator.MODE_GROUP, mode);
                return PlaybackDecision.ACCEPT;
            }, SETTINGS, f * 20L);
            energy += rms(out, 1, 0);
            for (int i = 0; i < out.length; i += 2) assertEquals(out[i], out[i + 1]);
        }
        assertTrue(energy > 1000);
    }

    @Test
    void voiceActivityDetection() {
        CaptureProcessor p = new CaptureProcessor();
        p.configure(1.0, false, false, -40);
        short[] quiet = sine(200, 30, 0);
        for (int i = 0; i < 20; i++) {
            p.process(quiet.clone(), 960);
        }
        assertFalse(p.voiceDetected());
        assertTrue(p.process(sine(200, 8000, 0), 960));
        assertTrue(p.levelDb() > -20 && p.levelDb() < 0);
    }
}
