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

/** Builds {@link Summariser} per call on the named {@code deep} model (ADR-0006), with no tools. */
@ApplicationScoped
public class LangChainSummaryAnalyst implements SummaryAnalyst {

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    @Inject
    @ModelName("deep")
    ChatModel deep;

    @ConfigProperty(name = "quarkus.langchain4j.anthropic.deep.chat-model.model-name")
    String model;

    private volatile String preamble;

    @Override
    public Result<SummaryVerdict> rank(SummaryInput input) {
        Summariser summariser = AiServices.builder(Summariser.class)
                .chatModel(deep)
                // A fresh memory per call: without it, quarkus-langchain4j's default memory carries
                // earlier calls into later ones (constitution II: each call is independent).
                .chatMemory(MessageWindowChatMemory.withMaxMessages(4))
                .build();
        return summariser.rank(userMessage(input));
    }

    String userMessage(SummaryInput input) {
        try {
            return preamble() + "\n" + JSON.writeValueAsString(input);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private String preamble() {
        String p = preamble;
        if (p == null) {
            try (InputStream in = getClass().getResourceAsStream("/prompts/summary-user.txt")) {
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
