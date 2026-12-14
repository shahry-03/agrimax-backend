package com.agrimax.ai.exception;

import com.agrimax.ai.llm.LlmException;
import com.agrimax.common.dto.ApiResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;

/**
 * Maps external AI / STT / TTS upstream failures and timeouts to clean 502 / 503 / 504 JSON responses.
 */
@Slf4j
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AiExceptionHandler {

    @ExceptionHandler(LlmException.class)
    public ResponseEntity<ApiResponse<Void>> handleLlmException(LlmException ex) {
        if (isTimeout(ex)) {
            log.warn("[AI] LLM upstream timeout: {}", ex.getMessage());
            return timeoutResponse();
        }
        if (ex.isRateLimited() || (ex.getMessage() != null && ex.getMessage().toLowerCase().contains("cooldown"))) {
            log.warn("[AI] LLM service unavailable: {}", ex.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(ApiResponse.error("AI_SERVICE_UNAVAILABLE",
                            "AI service is temporarily busy. Please try again shortly.",
                            "AI سروس عارضی طور پر مصروف ہے۔ براہ کرم تھوڑی دیر بعد کوشش کریں۔"));
        }
        log.error("[AI] LLM upstream error: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(ApiResponse.error("AI_UPSTREAM_ERROR",
                        "AI service encountered an upstream error. Please try again.",
                        "AI سروس میں عارضی خرابی آ گئی۔ دوبارہ کوشش کریں۔"));
    }

    @ExceptionHandler(WhisperException.class)
    public ResponseEntity<ApiResponse<Void>> handleWhisperException(WhisperException ex) {
        if (isTimeout(ex)) {
            log.warn("[AI] Whisper STT timeout: {}", ex.getMessage());
            return timeoutResponse();
        }
        log.error("[AI] Whisper STT error: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(ApiResponse.error("STT_UPSTREAM_ERROR",
                        "Speech transcription service failed. Please try again.",
                        "آواز کو متن میں تبدیل نہیں کیا جا سکا۔ دوبارہ کوشش کریں۔"));
    }

    @ExceptionHandler(TtsException.class)
    public ResponseEntity<ApiResponse<Void>> handleTtsException(TtsException ex) {
        if (isTimeout(ex)) {
            log.warn("[AI] TTS timeout: {}", ex.getMessage());
            return timeoutResponse();
        }
        log.error("[AI] TTS error: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiResponse.error("TTS_UNAVAILABLE",
                        "Text-to-speech service is temporarily unavailable.",
                        "آواز سروس عارضی طور پر دستیاب نہیں ہے۔"));
    }

    @ExceptionHandler(ResourceAccessException.class)
    public ResponseEntity<ApiResponse<Void>> handleResourceAccess(ResourceAccessException ex) {
        if (isTimeout(ex)) {
            log.warn("[AI] External HTTP timeout: {}", ex.getMessage());
            return timeoutResponse();
        }
        log.error("[AI] External HTTP connection error: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(ApiResponse.error("UPSTREAM_UNREACHABLE",
                        "Upstream AI service is temporarily unreachable.",
                        "بیرونی سروس سے رابطہ نہیں ہو سکا۔ دوبارہ کوشش کریں۔"));
    }

    private ResponseEntity<ApiResponse<Void>> timeoutResponse() {
        return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT)
                .body(ApiResponse.error("UPSTREAM_TIMEOUT",
                        "AI service timed out. Please try again.",
                        "سروس کا وقت ختم ہو گیا۔ براہ کرم دوبارہ کوشش کریں۔"));
    }

    private static boolean isTimeout(Throwable throwable) {
        Throwable cur = throwable;
        int depth = 0;
        while (cur != null && depth++ < 10) {
            if (cur instanceof HttpTimeoutException || cur instanceof SocketTimeoutException) {
                return true;
            }
            String msg = cur.getMessage();
            if (msg != null && msg.toLowerCase().contains("timed out")) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }
}
