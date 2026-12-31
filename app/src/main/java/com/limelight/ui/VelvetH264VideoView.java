package com.limelight.ui;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import android.view.TextureView;

import java.nio.ByteBuffer;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Hardware-accelerated H.264 Annex-B video player using TextureView + MediaCodec.
 * Uses TextureView (not SurfaceView) so rounded corners, dragging, swipe animations,
 * and overlay stacking over Moonlight's StreamView work smoothly without Z-order conflicts.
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

    private static final int MAX_QUEUED_PACKETS = 30;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService decoderExecutor = Executors.newSingleThreadExecutor();
    private final ConcurrentLinkedQueue<H264Packet> packetQueue = new ConcurrentLinkedQueue<>();
    private final AtomicInteger queuedCount = new AtomicInteger(0);
    private final Listener listener;
    private final MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();

    private volatile ScaleMode scaleMode = ScaleMode.FIT_CENTER;
    private volatile Surface activeSurface;
    private volatile boolean waitingForKeyframe = true;
    private volatile boolean firstFrameNotified;
    private volatile int videoWidth;
    private volatile int videoHeight;

    private MediaCodec codec;
    private int configuredWidth;
    private int configuredHeight;
    private long ptsUs;
    private volatile boolean draining;

    public VelvetH264VideoView(Context context, ScaleMode scaleMode, Listener listener) {
        super(context);
        this.scaleMode = scaleMode != null ? scaleMode : ScaleMode.FIT_CENTER;
        this.listener = listener;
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
        if (activeSurface == null || !activeSurface.isValid()) {
            waitingForKeyframe = true;
            return;
        }

        if (queuedCount.get() >= MAX_QUEUED_PACKETS) {
            drainPacketQueue();
            waitingForKeyframe = true;
            notifySurfaceReady();
        }

        if (waitingForKeyframe) {
            if (!keyFrame) {
                return;
            }
            waitingForKeyframe = false;
        }

        packetQueue.offer(new H264Packet(packet, offset, length, width, height, keyFrame));
        queuedCount.incrementAndGet();
        scheduleDrain();
    }

    public void releaseDecoder() {
        drainPacketQueue();
        waitingForKeyframe = true;
        firstFrameNotified = false;
        decoderExecutor.execute(this::releaseCodecInternal);
    }

    private void drainPacketQueue() {
        while (packetQueue.poll() != null) {
            queuedCount.decrementAndGet();
        }
    }

    private void scheduleDrain() {
        if (draining) {
            return;
        }
        draining = true;
        decoderExecutor.execute(() -> {
            try {
                H264Packet pkt;
                while ((pkt = packetQueue.poll()) != null) {
                    queuedCount.decrementAndGet();
                    decodePacketInternal(pkt);
                }
            } finally {
                draining = false;
                if (!packetQueue.isEmpty()) {
                    scheduleDrain();
                }
            }
        });
    }

    private void decodePacketInternal(H264Packet pkt) {
        Surface surface = activeSurface;
        if (surface == null || !surface.isValid()) {
            waitingForKeyframe = true;
            return;
        }

        try {
            if (codec == null || configuredWidth != pkt.width || configuredHeight != pkt.height) {
                if (!pkt.keyFrame) {
                    waitingForKeyframe = true;
                    notifySurfaceReady();
                    return;
                }
                releaseCodecInternal();
                MediaFormat format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, pkt.width, pkt.height);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    try {
                        format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
                    } catch (Throwable ignored) {
                    }
                }
                MediaCodec newCodec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
                newCodec.configure(format, surface, null, 0);
                newCodec.start();
                codec = newCodec;
                configuredWidth = pkt.width;
                configuredHeight = pkt.height;
                ptsUs = 0L;
                firstFrameNotified = false;

                if (videoWidth != pkt.width || videoHeight != pkt.height) {
                    videoWidth = pkt.width;
                    videoHeight = pkt.height;
                    mainHandler.post(this::updateTransformMatrix);
                }
            }

            int inputIdx = codec.dequeueInputBuffer(8000L);
            if (inputIdx >= 0) {
                ByteBuffer inputBuf = codec.getInputBuffer(inputIdx);
                if (inputBuf != null) {
                    inputBuf.clear();
                    int copyLen = Math.min(pkt.length, inputBuf.remaining());
                    inputBuf.put(pkt.data, pkt.offset, copyLen);
                    ptsUs += 16667L;
                    int flags = pkt.keyFrame ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                    codec.queueInputBuffer(inputIdx, 0, copyLen, ptsUs, flags);
                }
            } else {
                drainOutputBuffers();
                return;
            }

            drainOutputBuffers();
        } catch (Throwable t) {
            releaseCodecInternal();
            waitingForKeyframe = true;
            notifySurfaceReady();
        }
    }

    private void drainOutputBuffers() {
        if (codec == null) return;
        for (int i = 0; i < 8; i++) {
            int outIdx = codec.dequeueOutputBuffer(bufferInfo, 0L);
            if (outIdx >= 0) {
                codec.releaseOutputBuffer(outIdx, true);
                if (!firstFrameNotified) {
                    firstFrameNotified = true;
                    if (listener != null) {
                        mainHandler.post(listener::onFirstFrameRendered);
                    }
                }
            } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                try {
                    MediaFormat outFmt = codec.getOutputFormat();
                    int w = outFmt.getInteger(MediaFormat.KEY_WIDTH);
                    int h = outFmt.getInteger(MediaFormat.KEY_HEIGHT);
                    if (w > 0 && h > 0 && (w != videoWidth || h != videoHeight)) {
                        videoWidth = w;
                        videoHeight = h;
                        mainHandler.post(this::updateTransformMatrix);
                    }
                } catch (Throwable ignored) {
                }
            } else {
                break;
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
        activeSurface = new Surface(surfaceTexture);
        waitingForKeyframe = true;
        firstFrameNotified = false;
        updateTransformMatrix();
        notifySurfaceReady();
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture surfaceTexture, int width, int height) {
        updateTransformMatrix();
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture surfaceTexture) {
        Surface old = activeSurface;
        activeSurface = null;
        drainPacketQueue();
        waitingForKeyframe = true;
        firstFrameNotified = false;
        decoderExecutor.execute(() -> {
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
