package com.limelight.ui;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.view.Surface;
import android.view.TextureView;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Hardware-accelerated H.264 Annex-B video player using TextureView + MediaCodec.
 * Uses asynchronous MediaCodec.Callback on a dedicated high-priority HandlerThread (API 23+)
 * so input packets are never silently dropped on transient buffer pressure and decoded output
 * frames are rendered immediately upon completion.
 *
 * Keeps TextureView (not SurfaceView) so rounded corners, dragging, swipe animations,
 * and overlay stacking over Moonlight's StreamView work cleanly without Z-order conflicts.
 */
public final class VelvetH264VideoView extends TextureView implements TextureView.SurfaceTextureListener {
    public enum ScaleMode {
        FIT_CENTER,
        CENTER_CROP
    }

    public interface Listener {
        void onFirstFrameRendered();
        void onSurfaceReady();
    }

    private static final class H264Packet {
        final byte[] data;
        final int offset;
        final int length;
        final int width;
        final int height;
        final boolean keyFrame;

        H264Packet(byte[] data, int offset, int length, int width, int height, boolean keyFrame) {
            this.data = data;
            this.offset = offset;
            this.length = length;
            this.width = width;
            this.height = height;
            this.keyFrame = keyFrame;
        }
    }

    private static final int MAX_QUEUED_PACKETS = 45;
    private static final int MAX_INCOMING_PACKETS = 90;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final HandlerThread codecThread;
    private final Handler codecHandler;
    private final ConcurrentLinkedQueue<H264Packet> incomingQueue = new ConcurrentLinkedQueue<>();
    private final AtomicInteger incomingCount = new AtomicInteger(0);
    private final AtomicBoolean pumpScheduled = new AtomicBoolean(false);
    private final Listener listener;

    private volatile ScaleMode scaleMode = ScaleMode.FIT_CENTER;
    private volatile Surface activeSurface;
    private volatile int videoWidth;
    private volatile int videoHeight;

    // Accessed strictly on codecHandler
    private final ArrayDeque<H264Packet> pendingPackets = new ArrayDeque<>();
    private final ArrayDeque<Integer> availableInputIndices = new ArrayDeque<>();
    private final MediaCodec.BufferInfo syncBufferInfo = new MediaCodec.BufferInfo();
    private MediaCodec codec;
    private int codecGeneration;
    private int configuredWidth;
    private int configuredHeight;
    private boolean waitingForKeyframe = true;
    private boolean firstFrameNotified;
    private boolean useAsyncCallback;
    private long ptsUs;

    private final Runnable pumpRunnable = new Runnable() {
        @Override
        public void run() {
            pumpScheduled.set(false);
            drainIncomingToPending();
            pumpOnCodecThread();
        }
    };

    public VelvetH264VideoView(Context context, ScaleMode scaleMode, Listener listener) {
        super(context);
        this.scaleMode = scaleMode != null ? scaleMode : ScaleMode.FIT_CENTER;
        this.listener = listener;
        this.codecThread = new HandlerThread("VelvetH264Decoder", Process.THREAD_PRIORITY_DISPLAY);
        this.codecThread.start();
        this.codecHandler = new Handler(codecThread.getLooper());
        setOpaque(false);
        setSurfaceTextureListener(this);
    }

    public void setScaleMode(ScaleMode mode) {
        this.scaleMode = mode != null ? mode : ScaleMode.FIT_CENTER;
        mainHandler.post(this::updateTransformMatrix);
    }

    public void feedPacket(byte[] packet, int offset, int length, int width, int height, boolean keyFrame) {
        if (packet == null || length <= 0 || width < 2 || height < 2) {
            return;
        }
        Surface surface = activeSurface;
        if (surface == null || !surface.isValid()) {
            return;
        }

        if (incomingCount.get() >= MAX_INCOMING_PACKETS) {
            H264Packet dropped;
            while ((dropped = incomingQueue.poll()) != null) {
                incomingCount.decrementAndGet();
                if (dropped.keyFrame) {
                    // Re-keep this keyframe if we hit an IDR while clearing backlog
                    incomingQueue.offer(dropped);
                    incomingCount.incrementAndGet();
                    break;
                }
            }
        }

        incomingQueue.offer(new H264Packet(packet, offset, length, width, height, keyFrame));
        incomingCount.incrementAndGet();
        schedulePump();
    }

    public void releaseDecoder() {
        clearIncomingQueue();
        codecHandler.post(() -> {
            codecGeneration++;
            pendingPackets.clear();
            availableInputIndices.clear();
            waitingForKeyframe = true;
            firstFrameNotified = false;
            releaseCodecInternal();
        });
    }

    private void schedulePump() {
        if (pumpScheduled.compareAndSet(false, true)) {
            codecHandler.post(pumpRunnable);
        }
    }

    private void clearIncomingQueue() {
        while (incomingQueue.poll() != null) {
            incomingCount.decrementAndGet();
        }
    }

    private void drainIncomingToPending() {
        H264Packet pkt;
        while ((pkt = incomingQueue.poll()) != null) {
            incomingCount.decrementAndGet();
            if (pendingPackets.size() >= MAX_QUEUED_PACKETS) {
                if (!trimPendingToLatestKeyframe()) {
                    pendingPackets.clear();
                    waitingForKeyframe = true;
                    notifySurfaceReady();
                }
            }
            if (waitingForKeyframe) {
                if (!pkt.keyFrame) {
                    continue;
                }
                waitingForKeyframe = false;
            }
            pendingPackets.addLast(pkt);
        }
    }

    private boolean trimPendingToLatestKeyframe() {
        int index = 0;
        int lastKeyIdx = -1;
        Iterator<H264Packet> it = pendingPackets.iterator();
        while (it.hasNext()) {
            if (it.next().keyFrame) {
                lastKeyIdx = index;
            }
            index++;
        }
        if (lastKeyIdx <= 0) {
            return false;
        }
        for (int i = 0; i < lastKeyIdx; i++) {
            pendingPackets.pollFirst();
        }
        return !pendingPackets.isEmpty();
    }

    private void pumpOnCodecThread() {
        Surface surface = activeSurface;
        if (surface == null || !surface.isValid()) {
            pendingPackets.clear();
            availableInputIndices.clear();
            waitingForKeyframe = true;
            return;
        }

        while (!pendingPackets.isEmpty()) {
            H264Packet head = pendingPackets.peekFirst();
            if (head == null) {
                break;
            }

            if (codec == null || configuredWidth != head.width || configuredHeight != head.height) {
                if (!head.keyFrame) {
                    pendingPackets.pollFirst();
                    waitingForKeyframe = true;
                    notifySurfaceReady();
                    continue;
                }
                if (!createAndStartCodec(surface, head.width, head.height)) {
                    pendingPackets.clear();
                    availableInputIndices.clear();
                    waitingForKeyframe = true;
                    notifySurfaceReady();
                    return;
                }
            }

            if (useAsyncCallback) {
                Integer inputIdx = availableInputIndices.pollFirst();
                if (inputIdx == null) {
                    // Keep head packet safely queued until onInputBufferAvailable fires.
                    break;
                }
                pendingPackets.pollFirst();
                queuePacketToCodec(inputIdx, head);
            } else {
                int inputIdx = codec.dequeueInputBuffer(4000L);
                if (inputIdx >= 0) {
                    pendingPackets.pollFirst();
                    queuePacketToCodec(inputIdx, head);
                    drainSyncOutputBuffers();
                } else {
                    drainSyncOutputBuffers();
                    // Do not drop head; retry shortly.
                    if (!pendingPackets.isEmpty()) {
                        codecHandler.postDelayed(this::schedulePump, 2L);
                    }
                    break;
                }
            }
        }
    }

    private void queuePacketToCodec(int inputIdx, H264Packet pkt) {
        if (codec == null) {
            return;
        }
        try {
            ByteBuffer inputBuf = codec.getInputBuffer(inputIdx);
            if (inputBuf != null) {
                inputBuf.clear();
                int copyLen = Math.min(pkt.length, inputBuf.remaining());
                inputBuf.put(pkt.data, pkt.offset, copyLen);
                long nowUs = System.nanoTime() / 1000L;
                ptsUs = Math.max(ptsUs + 1L, nowUs);
                int flags = pkt.keyFrame ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                codec.queueInputBuffer(inputIdx, 0, copyLen, ptsUs, flags);
            } else {
                codec.queueInputBuffer(inputIdx, 0, 0, 0L, 0);
            }
        } catch (Throwable t) {
            releaseCodecInternal();
            waitingForKeyframe = true;
            notifySurfaceReady();
        }
    }

    private boolean createAndStartCodec(Surface surface, int width, int height) {
        releaseCodecInternal();
        final int gen = ++codecGeneration;
        availableInputIndices.clear();

        if (tryConfigureCodec(surface, width, height, true, gen)) {
            return true;
        }
        releaseCodecInternal();
        availableInputIndices.clear();
        return tryConfigureCodec(surface, width, height, false, gen);
    }

    private boolean tryConfigureCodec(Surface surface, int width, int height, boolean realtimeHints, final int gen) {
        MediaCodec newCodec = null;
        try {
            MediaFormat format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, Math.max(512 * 1024, width * height));
            if (realtimeHints) {
                format.setInteger(MediaFormat.KEY_FRAME_RATE, 60);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    format.setInteger(MediaFormat.KEY_PRIORITY, 0);
                    format.setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE);
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
                }
            }

            newCodec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                useAsyncCallback = true;
                newCodec.setCallback(new MediaCodec.Callback() {
                    @Override
                    public void onInputBufferAvailable(MediaCodec mc, int index) {
                        if (gen != codecGeneration || mc != codec) {
                            return;
                        }
                        availableInputIndices.addLast(index);
                        drainIncomingToPending();
                        pumpOnCodecThread();
                    }

                    @Override
                    public void onOutputBufferAvailable(MediaCodec mc, int index, MediaCodec.BufferInfo info) {
                        if (gen != codecGeneration || mc != codec) {
                            return;
                        }
                        try {
                            mc.releaseOutputBuffer(index, true);
                            notifyFirstFrameIfNeeded();
                        } catch (Throwable t) {
                            releaseCodecInternal();
                            waitingForKeyframe = true;
                            notifySurfaceReady();
                        }
                    }

                    @Override
                    public void onError(MediaCodec mc, MediaCodec.CodecException e) {
                        if (gen != codecGeneration || mc != codec) {
                            return;
                        }
                        releaseCodecInternal();
                        waitingForKeyframe = true;
                        notifySurfaceReady();
                    }

                    @Override
                    public void onOutputFormatChanged(MediaCodec mc, MediaFormat outFmt) {
                        if (gen != codecGeneration || mc != codec) {
                            return;
                        }
                        handleOutputFormatChanged(outFmt);
                    }
                }, codecHandler);
            } else {
                useAsyncCallback = false;
            }

            newCodec.configure(format, surface, null, 0);
            newCodec.start();

            codec = newCodec;
            configuredWidth = width;
            configuredHeight = height;
            firstFrameNotified = false;
            ptsUs = 0L;

            if (videoWidth != width || videoHeight != height) {
                videoWidth = width;
                videoHeight = height;
                mainHandler.post(this::updateTransformMatrix);
            }
            return true;
        } catch (Throwable t) {
            if (newCodec != null) {
                try {
                    newCodec.release();
                } catch (Throwable ignored) {
                }
            }
            return false;
        }
    }

    private void drainSyncOutputBuffers() {
        if (codec == null) {
            return;
        }
        for (int i = 0; i < 16; i++) {
            try {
                int outIdx = codec.dequeueOutputBuffer(syncBufferInfo, 0L);
                if (outIdx >= 0) {
                    codec.releaseOutputBuffer(outIdx, true);
                    notifyFirstFrameIfNeeded();
                } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    handleOutputFormatChanged(codec.getOutputFormat());
                } else {
                    break;
                }
            } catch (Throwable t) {
                releaseCodecInternal();
                waitingForKeyframe = true;
                notifySurfaceReady();
                break;
            }
        }
    }

    private void handleOutputFormatChanged(MediaFormat outFmt) {
        if (outFmt == null) {
            return;
        }
        try {
            int w = outFmt.getInteger(MediaFormat.KEY_WIDTH);
            int h = outFmt.getInteger(MediaFormat.KEY_HEIGHT);
            if (w > 0 && h > 0 && (w != videoWidth || h != videoHeight)) {
                videoWidth = w;
                videoHeight = h;
                mainHandler.post(this::updateTransformMatrix);
            }
        } catch (Throwable ignored) {
        }
    }

    private void notifyFirstFrameIfNeeded() {
        if (!firstFrameNotified) {
            firstFrameNotified = true;
            if (listener != null) {
                mainHandler.post(listener::onFirstFrameRendered);
            }
        }
    }

    private void releaseCodecInternal() {
        if (codec != null) {
            try {
                codec.stop();
            } catch (Throwable ignored) {
            }
            try {
                codec.release();
            } catch (Throwable ignored) {
            }
            codec = null;
        }
        availableInputIndices.clear();
        configuredWidth = 0;
        configuredHeight = 0;
    }

    private void notifySurfaceReady() {
        if (listener != null) {
            mainHandler.post(listener::onSurfaceReady);
        }
    }

    private void updateTransformMatrix() {
        int viewW = getWidth();
        int viewH = getHeight();
        int vidW = videoWidth;
        int vidH = videoHeight;
        if (viewW <= 0 || viewH <= 0 || vidW <= 0 || vidH <= 0) {
            return;
        }

        float viewRatio = (float) viewW / (float) viewH;
        float videoRatio = (float) vidW / (float) vidH;
        float scaleX = 1f;
        float scaleY = 1f;

        if (scaleMode == ScaleMode.CENTER_CROP) {
            if (videoRatio > viewRatio) {
                scaleX = videoRatio / viewRatio;
            } else {
                scaleY = viewRatio / videoRatio;
            }
        } else {
            if (videoRatio > viewRatio) {
                scaleY = viewRatio / videoRatio;
            } else {
                scaleX = videoRatio / viewRatio;
            }
        }

        Matrix matrix = new Matrix();
        matrix.setScale(scaleX, scaleY, viewW * 0.5f, viewH * 0.5f);
        setTransform(matrix);
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture surfaceTexture, int width, int height) {
        final Surface newSurface = new Surface(surfaceTexture);
        activeSurface = newSurface;
        clearIncomingQueue();
        codecHandler.post(() -> {
            codecGeneration++;
            pendingPackets.clear();
            availableInputIndices.clear();
            waitingForKeyframe = true;
            firstFrameNotified = false;
            releaseCodecInternal();
            notifySurfaceReady();
        });
        updateTransformMatrix();
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture surfaceTexture, int width, int height) {
        updateTransformMatrix();
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture surfaceTexture) {
        final Surface old = activeSurface;
        activeSurface = null;
        clearIncomingQueue();
        codecHandler.post(() -> {
            codecGeneration++;
            pendingPackets.clear();
            availableInputIndices.clear();
            waitingForKeyframe = true;
            firstFrameNotified = false;
            releaseCodecInternal();
            if (old != null) {
                try {
                    old.release();
                } catch (Throwable ignored) {
                }
            }
        });
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture surfaceTexture) {
    }
}
