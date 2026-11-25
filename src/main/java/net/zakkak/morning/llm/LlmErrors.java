package net.zakkak.morning.llm;

import java.net.ConnectException;
import java.net.UnknownHostException;

import javax.net.ssl.SSLException;

import dev.langchain4j.exception.AuthenticationException;
import dev.langchain4j.exception.HttpException;
import dev.langchain4j.exception.TimeoutException;
import net.zakkak.morning.config.SecretPatterns;

/** Classifies the first LLM failure of a run (002 FR-006c); shared by every LLM use. */
public final class LlmErrors {

    private LlmErrors() {
    }

    /** FR-006c. Only statuses and exception types are kept: never request or response bodies. */
    public static LlmError classify(Throwable e) {
        Integer status = null;
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof AuthenticationException) {
                return new LlmError(LlmError.Kind.KEY_REJECTED, "HTTP 401");
            }
            if (t instanceof HttpException h) {
                status = h.statusCode();
                break;
            }
            Integer s = statusOf(t);
            if (s != null) {
                status = s;
                break;
            }
            if (t instanceof ConnectException || t instanceof UnknownHostException || t instanceof SSLException
                    || t instanceof TimeoutException
                    || t instanceof java.util.concurrent.TimeoutException || t instanceof java.net.SocketTimeoutException
                    || t instanceof java.nio.channels.UnresolvedAddressException
                    || isVertxConnectionFailure(t)) {
                return new LlmError(LlmError.Kind.UNREACHABLE, describe(t));
            }
        }
        if (status != null && (status == 401 || status == 403)) {
            return new LlmError(LlmError.Kind.KEY_REJECTED, "HTTP " + status);
        }
        if (status != null) {
            return new LlmError(LlmError.Kind.REQUEST_FAILED, "HTTP " + status);
        }
        return new LlmError(LlmError.Kind.REQUEST_FAILED, e.getClass().getSimpleName());
    }

    /** The HTTP status of a JAX-RS client exception, read reflectively to avoid a compile dependency. */
    private static Integer statusOf(Throwable t) {
        try {
            Object response = t.getClass().getMethod("getResponse").invoke(t);
            if (response != null) {
                return (Integer) response.getClass().getMethod("getStatus").invoke(response);
            }
        } catch (ReflectiveOperationException | ClassCastException ignored) {
            // not a JAX-RS exception
        }
        return null;
    }

    private static boolean isVertxConnectionFailure(Throwable t) {
        String name = t.getClass().getName();
        return name.equals("io.vertx.core.impl.NoStackTraceThrowable") && String.valueOf(t.getMessage()).contains("onnection")
                || name.endsWith("ConnectTimeoutException") || name.endsWith("AnnotatedConnectException");
    }

    private static String describe(Throwable t) {
        String m = t.getMessage();
        String base = t.getClass().getSimpleName();
        return m == null || m.isBlank() ? base : base + ": " + SecretPatterns.redact(m.lines().findFirst().orElse(""));
    }
}
