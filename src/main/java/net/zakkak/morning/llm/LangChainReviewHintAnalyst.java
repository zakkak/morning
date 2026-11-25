package net.zakkak.morning.llm;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.Result;
import io.quarkiverse.langchain4j.ModelName;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/** Builds {@link ReviewHinter} per call on the named {@code fast} model (ADR-0006), with no tools. */
@ApplicationScoped
public class LangChainReviewHintAnalyst implements ReviewHintAnalyst {

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    @Inject
    @ModelName("fast")
    ChatModel fast;

    @ConfigProperty(name = "quarkus.langchain4j.anthropic.fast.chat-model.model-name")
    String model;

    private volatile String preamble;

    @Override
    public Result<ReviewHint> hint(ReviewHintInput input) {
        ReviewHinter hinter = AiServices.builder(ReviewHinter.class)
                .chatModel(fast)
                // A fresh memory per call: without it, quarkus-langchain4j's default memory carries
                // earlier hints into later calls (constitution II: each call is independent).
                .chatMemory(MessageWindowChatMemory.withMaxMessages(4))
                .build();
        return hinter.hint(userMessage(input));
    }

    String userMessage(ReviewHintInput input) {
        try {
            return preamble() + "\n" + JSON.writeValueAsString(input);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private String preamble() {
        String p = preamble;
        if (p == null) {
            try (InputStream in = getClass().getResourceAsStream("/prompts/review-hint-user.txt")) {
                p = new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            preamble = p;
        }
        return p;
    }

    @Override
    public String model() {
        return model;
    }
}
