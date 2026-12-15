package com.agrimax.ai.service.whisper;

import com.agrimax.ai.dto.request.AudioInput;

import java.util.Locale;
import java.util.Set;

/**
 * Resolves a Whisper-compatible audio filename and extension from magic bytes,
 * MIME type, and original filename so mislabeled mobile Safari/Android uploads
 * decode cleanly across STT providers.
 */
public final class AudioFormatResolver {

    private static final Set<String> ACCEPTED_EXTENSIONS = Set.of(
            "flac", "mp3", "mp4", "mpeg", "mpga", "m4a", "ogg", "wav", "webm"
    );

    private AudioFormatResolver() {
    }

    public static String resolveFilename(AudioInput input) {
        if (input == null) {
            return "audio.webm";
        }
        return "audio." + resolveExtension(input.audioBytes(), input.contentType(), input.filename());
    }

    public static String resolveExtension(byte[] bytes, String contentType, String originalFilename) {
        String fromMagic = detectFromMagicBytes(bytes);
        if (fromMagic != null) {
            return fromMagic;
        }

        String fromMime = detectFromMimeType(contentType);
        if (fromMime != null) {
            return fromMime;
        }

        String fromName = detectFromFilename(originalFilename);
        if (fromName != null) {
            return fromName;
        }

        return "webm";
    }

    private static String detectFromMagicBytes(byte[] bytes) {
        if (bytes == null || bytes.length < 2) {
            return null;
        }

        // ISO BMFF (MP4 / M4A recorded by iOS Safari MediaRecorder)
        if (bytes.length >= 8
                && bytes[4] == 'f' && bytes[5] == 't' && bytes[6] == 'y' && bytes[7] == 'p') {
            return "m4a";
        }

        // EBML / WebM
        if (bytes.length >= 4
                && (bytes[0] & 0xFF) == 0x1A
                && (bytes[1] & 0xFF) == 0x45
                && (bytes[2] & 0xFF) == 0xDF
                && (bytes[3] & 0xFF) == 0xA3) {
            return "webm";
        }

        // Ogg container
        if (bytes.length >= 4
                && bytes[0] == 'O' && bytes[1] == 'g' && bytes[2] == 'g' && bytes[3] == 'S') {
            return "ogg";
        }

        // RIFF / WAV
        if (bytes.length >= 4
                && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F') {
            return "wav";
        }

        // FLAC
        if (bytes.length >= 4
                && bytes[0] == 'f' && bytes[1] == 'L' && bytes[2] == 'a' && bytes[3] == 'C') {
            return "flac";
        }

        // MP3 with ID3 tag or raw frame sync
        if (bytes.length >= 3 && bytes[0] == 'I' && bytes[1] == 'D' && bytes[2] == '3') {
            return "mp3";
        }
        int b1 = bytes[1] & 0xFE;
        if ((bytes[0] & 0xFF) == 0xFF && (b1 == 0xFA || b1 == 0xF2 || b1 == 0xE2)) {
            return "mp3";
        }

        return null;
    }

    private static String detectFromMimeType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return null;
        }
        String m = contentType.toLowerCase(Locale.ROOT);
        if (m.contains("wav")) return "wav";
        if (m.contains("flac")) return "flac";
        if (m.contains("mp3") || m.contains("mpeg")) return "mp3";
        if (m.contains("ogg")) return "ogg";
        if (m.contains("mp4") || m.contains("m4a") || m.contains("aac") || m.contains("3gp")) return "m4a";
        if (m.contains("webm")) return "webm";
        if (m.contains("opus")) return "ogg";
        return null;
    }

    private static String detectFromFilename(String filename) {
        if (filename == null || filename.isBlank()) {
            return null;
        }
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return null;
        }
        String ext = filename.substring(dot + 1).trim().toLowerCase(Locale.ROOT);
        return ACCEPTED_EXTENSIONS.contains(ext) ? ext : null;
    }
}
