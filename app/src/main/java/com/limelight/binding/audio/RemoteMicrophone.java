package com.limelight.binding.audio;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Process;

import com.limelight.LimeLog;
import com.limelight.nvstream.jni.MoonBridge;

/** Owns the Android recorder and leaves the packet sequence continuous across mute and unmute. */
public final class RemoteMicrophone {
    private static final int SAMPLE_RATE = 48000;
    private static final int FRAME_SAMPLES = 960;
    private static final int CHANNEL = AudioFormat.CHANNEL_IN_MONO;
    private static final int PCM_FORMAT = AudioFormat.ENCODING_PCM_16BIT;

    private final Runnable onError;
    private Capture capture;
    private boolean requested;
    private int sequence;
    private int timestamp;
    private volatile int gain = 100;

    public RemoteMicrophone(Runnable onError) {
        this.onError = onError;
    }

    public void setGain(int gain) {
        this.gain = gain;
    }

    public synchronized void setCapturing(boolean enabled) {
        requested = enabled;
        if (!enabled && capture != null && !capture.cancelled) {
            capture.cancelled = true;
            if (capture.recorder != null) {
                stopRecorder(capture.recorder);
            }
        }
        startIfRequested();
    }

    public synchronized boolean isRequested() {
        return requested;
    }

    private void startIfRequested() {
        if (requested && capture == null) {
            capture = new Capture();
            capture.start();
        }
    }

    private static void stopRecorder(AudioRecord recorder) {
        if (recorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
            try {
                recorder.stop();
            } catch (IllegalStateException e) {
                LimeLog.warning("Android microphone stopped unexpectedly");
            }
        }
    }

    private final class Capture extends Thread {
        private AudioRecord recorder;
        private volatile boolean cancelled;

        Capture() {
            super("Remote microphone");
        }

        @Override
        public void run() {
            long encoder = 0;
            boolean failed = false;
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
                encoder = MoonBridge.createMicrophoneEncoder();
                failed = encoder == 0 || !record(encoder);
            } catch (IllegalStateException | IllegalArgumentException | SecurityException e) {
                LimeLog.warning("Remote microphone capture failed: " + e.getClass().getSimpleName());
                failed = true;
            } finally {
                MoonBridge.destroyMicrophoneEncoder(encoder);
                synchronized (RemoteMicrophone.this) {
                    if (recorder != null) {
                        stopRecorder(recorder);
                        recorder.release();
                    }
                    capture = null;
                    if (failed && !cancelled) {
                        requested = false;
                        onError.run();
                    }
                    startIfRequested();
                }
            }
        }

        @SuppressLint("MissingPermission") // Game only starts capture after checking RECORD_AUDIO.
        private boolean record(long encoder) {
            synchronized (RemoteMicrophone.this) {
                if (cancelled) {
                    return true;
                }
                int minBytes = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, PCM_FORMAT);
                if (minBytes <= 0) {
                    return false;
                }
                recorder = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                        SAMPLE_RATE, CHANNEL, PCM_FORMAT, Math.max(minBytes, FRAME_SAMPLES * 4));
                if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                    return false;
                }
                recorder.startRecording();
                if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                    return false;
                }
            }

            short[] samples = new short[FRAME_SAMPLES];
            int offset = 0;
            while (!cancelled) {
                int read = recorder.read(samples, offset, FRAME_SAMPLES - offset);
                if (read <= 0) {
                    return cancelled;
                }
                offset += read;
                if (offset == FRAME_SAMPLES) {
                    synchronized (RemoteMicrophone.this) {
                        if (!cancelled) {
                            MoonBridge.sendMicrophoneFrame(encoder, samples, gain, sequence++, timestamp);
                            timestamp += FRAME_SAMPLES;
                        }
                    }
                    offset = 0;
                }
            }
            return true;
        }
    }
}
