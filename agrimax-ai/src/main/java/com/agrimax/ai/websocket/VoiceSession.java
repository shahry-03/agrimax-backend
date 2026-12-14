package com.agrimax.ai.websocket;

import lombok.Getter;
import lombok.Setter;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Getter
public class VoiceSession {
    private final String socketId;
    private final String sessionId;
    private final UUID userId;
    private final String languageHint;
    private final String token;

    @Setter private volatile String role;
    @Setter private volatile VoiceSessionState state = VoiceSessionState.IDLE;
    @Setter private volatile boolean interrupted = false;
    @Setter private volatile boolean processing = false;
    @Setter private volatile boolean continuousMode = false;
    @Setter private volatile long lastAudioChunkAt = System.currentTimeMillis();

    // Multi-turn dialog & financial confirmation state
    @Setter private volatile String pendingIntent;
    private final Map<String, Object> pendingSlots = new ConcurrentHashMap<>();
    @Setter private volatile boolean awaitingConfirmation = false;

    private final List<byte[]> audioChunks = new ArrayList<>();
    private long totalAudioBytes = 0L;
    private final Object sendLock = new Object();

    public VoiceSession(String socketId, String sessionId, UUID userId, String languageHint, String token) {
        this.socketId = socketId;
        this.sessionId = sessionId;
        this.userId = userId;
        this.languageHint = languageHint;
        this.token = token;
    }

    public synchronized void addAudioChunk(byte[] chunk) {
        this.audioChunks.add(chunk);
        this.totalAudioBytes += chunk.length;
        this.lastAudioChunkAt = System.currentTimeMillis();
    }

    public synchronized byte[] drainAudio() {
        ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(totalAudioBytes, Integer.MAX_VALUE));
        for (byte[] chunk : audioChunks) {
            out.writeBytes(chunk);
        }
        audioChunks.clear();
        totalAudioBytes = 0L;
        return out.toByteArray();
    }

    public synchronized long currentAudioSize() {
        return totalAudioBytes;
    }

    public void clearPendingDialog() {
        this.pendingIntent = null;
        this.pendingSlots.clear();
        this.awaitingConfirmation = false;
    }
}