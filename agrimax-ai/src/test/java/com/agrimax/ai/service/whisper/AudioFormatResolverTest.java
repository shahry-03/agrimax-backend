package com.agrimax.ai.service.whisper;

import com.agrimax.ai.dto.request.AudioInput;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AudioFormatResolverTest {

    @Test
    void detectsM4aFromMp4FtypMagicBytesEvenWhenMislabeledAsWebm() {
        byte[] ftypBytes = new byte[] { 0x00, 0x00, 0x00, 0x18, 'f', 't', 'y', 'p', 'm', 'p', '4', '2' };
        AudioInput input = new AudioInput(ftypBytes, "voice_command.webm", "audio/webm", null);
        assertEquals("audio.m4a", AudioFormatResolver.resolveFilename(input));
    }

    @Test
    void detectsWebmFromEbmlMagicBytesWithNullMime() {
        byte[] ebmlBytes = new byte[] { 0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 0x01, 0x00 };
        AudioInput input = new AudioInput(ebmlBytes, null, null, null);
        assertEquals("audio.webm", AudioFormatResolver.resolveFilename(input));
    }

    @Test
    void detectsOggWavFlacAndMp3MagicBytes() {
        assertEquals("ogg", AudioFormatResolver.resolveExtension(
                new byte[] { 'O', 'g', 'g', 'S', 0x00 }, "application/octet-stream", "clip.bin"));
        assertEquals("wav", AudioFormatResolver.resolveExtension(
                new byte[] { 'R', 'I', 'F', 'F', 0x00 }, null, null));
        assertEquals("flac", AudioFormatResolver.resolveExtension(
                new byte[] { 'f', 'L', 'a', 'C', 0x00 }, null, null));
        assertEquals("mp3", AudioFormatResolver.resolveExtension(
                new byte[] { 'I', 'D', '3', 0x04 }, null, null));
    }

    @Test
    void fallsBackToMimeTypesWhenMagicBytesDoNotMatch() {
        byte[] generic = new byte[] { 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08 };
        assertEquals("m4a", AudioFormatResolver.resolveExtension(generic, "audio/mp4;codecs=mp4a.40.2", null));
        assertEquals("m4a", AudioFormatResolver.resolveExtension(generic, "audio/aac", null));
        assertEquals("ogg", AudioFormatResolver.resolveExtension(generic, "audio/ogg;codecs=opus", null));
        assertEquals("webm", AudioFormatResolver.resolveExtension(generic, "audio/webm;codecs=opus", null));
    }

    @Test
    void fallsBackToDefaultWebmWhenNothingMatches() {
        byte[] unknown = new byte[] { 0x01, 0x02, 0x03 };
        assertEquals("audio.webm", AudioFormatResolver.resolveFilename(
                new AudioInput(unknown, "recording.unknown", "application/octet-stream", null)));
    }
}
