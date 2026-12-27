package dev.mcvoice.client.audio;

import java.util.UUID;

import dev.mcvoice.client.util.SequenceUnwrapper;

/** Mixer state of one remote speaker: jitter buffer, decoder, current gains for smooth ramps. */
final class SpeakerStream {
    final UUID speaker;
    final JitterBuffer jitter = new JitterBuffer();
    final OpusCodec.Decoder decoder = new OpusCodec.Decoder();
    final SequenceUnwrapper unwrap = new SequenceUnwrapper();
    final short[] pcm = new short[OpusCodec.FRAME_SAMPLES];
    long senderEpoch = -1;
    final BinauralFilter spatial = new BinauralFilter();
    double gainL, gainR;
    long lastFrameMs;
    volatile long lastEnqueueMs = Long.MIN_VALUE / 2;
    volatile boolean talking;
    volatile double levelDb = -100;
    boolean rejected;
    int decoderMode = -1;

    SpeakerStream(UUID speaker) {
        this.speaker = speaker;
        // counts as "just active" so a new stream is not reaped while it prebuffers
        this.lastFrameMs = System.currentTimeMillis();
    }

    void flush() {
        talking = false;
        spatial.reset();
        jitter.reset();
        decoder.reset();
        decoderMode = -1;
        unwrap.reset();
        senderEpoch = -1;
    }
}
